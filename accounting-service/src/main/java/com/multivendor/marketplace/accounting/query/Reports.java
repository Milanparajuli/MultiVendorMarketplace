package com.multivendor.marketplace.accounting.query;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.ledger.Accounts;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The books read back (guide 13.4-14.6). Every figure is summed from journal lines, so the reports always agree
 * with each other and with the journal. Balances are debit-positive; reports turn them to each type's natural side.
 */
@Service
@Transactional(readOnly = true)
public class Reports {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final JdbcClient jdbc;

    public Reports(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record TrialBalanceRow(String code, String name, String type, BigDecimal opening, BigDecimal debit, BigDecimal credit,
                                  BigDecimal closing) {
    }

    /** Per account: balance before {@code from}, movements in the range, balance at {@code to} (debit-positive). */
    public List<TrialBalanceRow> trialBalance(LocalDate from, LocalDate to) {
        requireRange(from, to);
        return jdbc.sql("""
                        select a.code, a.name, a.type, coalesce(m.opening, 0) as opening, coalesce(m.debit, 0) as debit,
                               coalesce(m.credit, 0) as credit, coalesce(m.closing, 0) as closing
                        from accounts a
                        left join (select l.account_id,
                                          sum(l.debit - l.credit) filter (where e.entry_date < :from) as opening,
                                          sum(l.debit) filter (where e.entry_date >= :from) as debit,
                                          sum(l.credit) filter (where e.entry_date >= :from) as credit,
                                          sum(l.debit - l.credit) as closing
                                   from journal_lines l join journal_entries e on e.id = l.entry_id
                                   where e.entry_date <= :to group by l.account_id) m on m.account_id = a.id
                        where a.active or coalesce(m.closing, 0) <> 0 or coalesce(m.debit, 0) <> 0 or coalesce(m.credit, 0) <> 0
                        order by a.code""")
                .param("from", from).param("to", to).query(TrialBalanceRow.class).list();
    }

    public record LedgerLine(UUID entryId, String number, LocalDate entryDate, String description, String reference, String partyName,
                             String memo, BigDecimal debit, BigDecimal credit, BigDecimal balance) {
    }

    public record Ledger(String code, String name, String type, BigDecimal opening, List<LedgerLine> lines, BigDecimal closing,
                         boolean more) {
    }

    /**
     * One account's movements with a running balance, optionally for one party (a store, an order, a supplier).
     *
     * @param page 0-based, {@code size} lines each
     */
    public Ledger ledger(String code, LocalDate from, LocalDate to, UUID partyId, int page, int size) {
        requireRange(from, to);
        var account = jdbc.sql("select id, code, name, type from accounts where code = :c").param("c", code)
                .query((rs, n) -> new Object[]{rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("type")}).optional()
                .orElseThrow(() -> new BusinessException(AccountingErrorCode.ACCOUNT_NOT_FOUND));
        UUID accountId = (UUID) account[0];
        BigDecimal opening = jdbc.sql("""
                        select coalesce(sum(l.debit - l.credit), 0) from journal_lines l join journal_entries e on e.id = l.entry_id
                        where l.account_id = :a and e.entry_date < :from and (cast(:party as uuid) is null or l.party_id = :party)""")
                .param("a", accountId).param("from", from).param("party", partyId).query(BigDecimal.class).single();
        List<LedgerLine> lines = jdbc.sql("""
                        select e.id as entry_id, e.number, e.entry_date, e.description, e.reference, l.party_name, l.memo, l.debit, l.credit,
                               :opening + sum(l.debit - l.credit) over (order by e.entry_date, e.number, l.line_no) as balance
                        from journal_lines l join journal_entries e on e.id = l.entry_id
                        where l.account_id = :a and e.entry_date between :from and :to and (cast(:party as uuid) is null or l.party_id = :party)
                        order by e.entry_date, e.number, l.line_no
                        limit :limit offset :offset""")
                .param("opening", opening).param("a", accountId).param("from", from).param("to", to).param("party", partyId)
                .param("limit", size + 1).param("offset", page * size).query(LedgerLine.class).list();
        boolean more = lines.size() > size;
        List<LedgerLine> shown = more ? lines.subList(0, size) : lines;
        BigDecimal closing = jdbc.sql("""
                        select coalesce(sum(l.debit - l.credit), 0) from journal_lines l join journal_entries e on e.id = l.entry_id
                        where l.account_id = :a and e.entry_date <= :to and (cast(:party as uuid) is null or l.party_id = :party)""")
                .param("a", accountId).param("to", to).param("party", partyId).query(BigDecimal.class).single();
        return new Ledger(code, (String) account[1], (String) account[2], opening, List.copyOf(shown), closing, more);
    }

    public record Amount(String code, String name, BigDecimal amount) {
    }

    /** Expenses by their profit and loss heading (staff costs, office and administrative expenses, ...). */
    public record Group(String name, BigDecimal amount) {
    }

    /**
     * nonDeductible: expenses the income tax return adds back (fines, donations beyond the limit) plus cash payments
     * above the s.21 limit; for the tax computation, not the accounts.
     */
    public record ProfitAndLoss(List<Amount> income, BigDecimal totalIncome, List<Amount> expenses, BigDecimal totalExpenses,
                                BigDecimal netProfit, List<Group> expenseGroups, BigDecimal nonDeductible) {
    }

    /** Income and expenses in the range, excluding the year-end closing entry (guide 14.3). */
    public ProfitAndLoss profitAndLoss(LocalDate from, LocalDate to) {
        requireRange(from, to);
        List<Amount> income = movement("INCOME", from, to, true);
        List<Amount> expenses = movement("EXPENSE", from, to, false);
        BigDecimal in = total(income);
        BigDecimal out = total(expenses);
        List<Group> groups = jdbc.sql("""
                        select coalesce(a.report_group, 'Other expenses') as name, sum(l.debit - l.credit) as amount
                        from journal_lines l join journal_entries e on e.id = l.entry_id join accounts a on a.id = l.account_id
                        where a.type = 'EXPENSE' and e.kind <> 'CLOSING' and e.entry_date between :from and :to
                        group by 1 having sum(l.debit - l.credit) <> 0 order by 2 desc""")
                .param("from", from).param("to", to).query(Group.class).list();
        BigDecimal nonDeductible = jdbc.sql("""
                        select coalesce(sum(l.debit - l.credit), 0)
                        from journal_lines l join journal_entries e on e.id = l.entry_id join accounts a on a.id = l.account_id
                        where a.type = 'EXPENSE' and e.kind <> 'CLOSING' and e.entry_date between :from and :to
                          and (not a.tax_deductible or e.cash_over_limit)""")
                .param("from", from).param("to", to).query(BigDecimal.class).single();
        return new ProfitAndLoss(income, in, expenses, out, in.subtract(out), groups, nonDeductible);
    }

    public record BalanceSheet(LocalDate asOf, List<Amount> assets, BigDecimal totalAssets, List<Amount> liabilities,
                               BigDecimal totalLiabilities, List<Amount> equity, BigDecimal totalEquity) {
    }

    /**
     * Position at the end of {@code asOf} (guide 14.4). Store payables and customer advances are split per party: credit
     * balances are liabilities, debit balances (a customer who still owes, a store that owes back) are receivables.
     * Equity includes the result not yet closed to retained earnings, so both sides always match.
     */
    public BalanceSheet balanceSheet(LocalDate asOf) {
        List<Object[]> balances = jdbc.sql("""
                        select a.code, a.name, a.type, coalesce(sum(l.debit - l.credit), 0) as balance
                        from accounts a join journal_lines l on l.account_id = a.id join journal_entries e on e.id = l.entry_id
                        where e.entry_date <= :d and a.code not in (:split)
                        group by a.code, a.name, a.type having sum(l.debit - l.credit) <> 0 order by a.code""")
                .param("d", asOf).param("split", List.of(Accounts.STORE_PAYABLES, Accounts.CUSTOMER_ADVANCES))
                .query((rs, n) -> new Object[]{rs.getString("code"), rs.getString("name"), rs.getString("type"), rs.getBigDecimal("balance")})
                .list();
        List<Amount> assets = new java.util.ArrayList<>();
        List<Amount> liabilities = new java.util.ArrayList<>();
        List<Amount> equity = new java.util.ArrayList<>();
        BigDecimal result = ZERO;
        for (Object[] b : balances) {
            BigDecimal balance = (BigDecimal) b[3];
            switch ((String) b[2]) {
                case "ASSET" -> assets.add(new Amount((String) b[0], (String) b[1], balance));
                case "LIABILITY" -> liabilities.add(new Amount((String) b[0], (String) b[1], balance.negate()));
                case "EQUITY" -> equity.add(new Amount((String) b[0], (String) b[1], balance.negate()));
                default -> result = result.subtract(balance);
            }
        }
        split(Accounts.STORE_PAYABLES, "Store payables", "Receivable from stores", asOf, assets, liabilities);
        split(Accounts.CUSTOMER_ADVANCES, "Customer advances and refunds due", "Customer receivables", asOf, assets, liabilities);
        equity.add(new Amount(null, "Profit or loss not yet closed", result));
        return new BalanceSheet(asOf, assets, total(assets), liabilities, total(liabilities), equity, total(equity));
    }

    public record CashFlow(List<Amount> lines, BigDecimal opening, BigDecimal net, BigDecimal closing) {
    }

    /**
     * Money in and out of cash, bank and wallet accounts (codes 11xx), grouped by what moved it (guide 14.5): it differs
     * from profit by exactly what is owed or held.
     */
    public CashFlow cashFlow(LocalDate from, LocalDate to) {
        requireRange(from, to);
        List<Amount> lines = jdbc.sql("""
                        select e.source_type as code,
                               case e.source_type when 'payment.received' then 'Received from customers'
                                                  when 'payment.refunded' then 'Refunded to customers'
                                                  when 'finance.payout-recorded' then 'Paid to stores'
                                                  when 'finance.payout-failed' then 'Failed store payouts returned'
                                                  when 'bill.paid' then 'Paid to suppliers'
                                                  when 'tax.deposited' then 'Taxes deposited with IRD'
                                                  else 'Other movements' end as name,
                               sum(l.debit - l.credit) as amount
                        from journal_lines l join journal_entries e on e.id = l.entry_id join accounts a on a.id = l.account_id
                        where a.code like '11%' and e.entry_date between :from and :to
                        group by e.source_type order by 3 desc""")
                .param("from", from).param("to", to).query(Amount.class).list();
        BigDecimal opening = jdbc.sql("""
                        select coalesce(sum(l.debit - l.credit), 0) from journal_lines l join journal_entries e on e.id = l.entry_id
                        join accounts a on a.id = l.account_id where a.code like '11%' and e.entry_date < :from""")
                .param("from", from).query(BigDecimal.class).single();
        BigDecimal net = total(lines);
        return new CashFlow(lines, opening, net, opening.add(net));
    }

    public record Funds(LocalDate asOf, BigDecimal cash, BigDecimal heldForStores, BigDecimal heldForCustomers, BigDecimal taxesDue,
                        BigDecimal marketplaceMoney) {
    }

    /** How much of the cash is really the marketplace's (guide 14.6): cash less what it holds for stores, customers and IRD. */
    public Funds funds(LocalDate asOf) {
        BigDecimal cash = balance("a.code like '11%'", asOf);
        BigDecimal stores = positivePartyTotal(Accounts.STORE_PAYABLES, asOf);
        BigDecimal customers = positivePartyTotal(Accounts.CUSTOMER_ADVANCES, asOf);
        BigDecimal vatOwed = balance("a.code = '" + Accounts.VAT_PAYABLE + "'", asOf).negate()
                .subtract(balance("a.code = '" + Accounts.VAT_RECEIVABLE + "'", asOf)).max(ZERO);
        BigDecimal taxes = vatOwed.add(balance("a.code = '" + Accounts.TDS_PAYABLE + "'", asOf).negate());
        return new Funds(asOf, cash, stores, customers, taxes, cash.subtract(stores).subtract(customers).subtract(taxes));
    }

    public record PartyBalance(UUID partyId, String partyName, BigDecimal balance) {
    }

    /** Credit-positive balance per party of a control account, e.g. what is owed to each store (guide 12.7). */
    public List<PartyBalance> partyBalances(String code, LocalDate asOf) {
        return jdbc.sql("""
                        select l.party_id, max(l.party_name) as party_name, sum(l.credit - l.debit) as balance
                        from journal_lines l join journal_entries e on e.id = l.entry_id join accounts a on a.id = l.account_id
                        where a.code = :c and l.party_id is not null and e.entry_date <= :d
                        group by l.party_id having sum(l.credit - l.debit) <> 0 order by 3 desc""")
                .param("c", code).param("d", asOf).query(PartyBalance.class).list();
    }

    private void split(String code, String liabilityName, String assetName, LocalDate asOf, List<Amount> assets, List<Amount> liabilities) {
        BigDecimal owed = positivePartyTotal(code, asOf);
        BigDecimal owing = partyBalances(code, asOf).stream().map(PartyBalance::balance).filter(b -> b.signum() < 0)
                .reduce(ZERO, BigDecimal::add).negate();
        BigDecimal unassigned = balance("a.code = '" + code + "'", asOf).negate().subtract(owed.subtract(owing));
        if (owed.add(unassigned).signum() != 0) {
            liabilities.add(new Amount(code, liabilityName, owed.add(unassigned)));
        }
        if (owing.signum() != 0) {
            assets.add(new Amount(code, assetName, owing));
        }
    }

    private BigDecimal positivePartyTotal(String code, LocalDate asOf) {
        return partyBalances(code, asOf).stream().map(PartyBalance::balance).filter(b -> b.signum() > 0).reduce(ZERO, BigDecimal::add);
    }

    private BigDecimal balance(String accountFilter, LocalDate asOf) {
        return jdbc.sql("select coalesce(sum(l.debit - l.credit), 0) from journal_lines l join journal_entries e on e.id = l.entry_id "
                        + "join accounts a on a.id = l.account_id where " + accountFilter + " and e.entry_date <= :d")
                .param("d", asOf).query(BigDecimal.class).single();
    }

    private List<Amount> movement(String type, LocalDate from, LocalDate to, boolean creditSide) {
        return jdbc.sql("""
                        select a.code, a.name, sum(l.credit - l.debit) * :sign as amount
                        from journal_lines l join journal_entries e on e.id = l.entry_id join accounts a on a.id = l.account_id
                        where a.type = :type and e.kind <> 'CLOSING' and e.entry_date between :from and :to
                        group by a.code, a.name having sum(l.credit - l.debit) <> 0 order by a.code""")
                .param("sign", creditSide ? 1 : -1).param("type", type).param("from", from).param("to", to).query(Amount.class).list();
    }

    private static BigDecimal total(List<Amount> amounts) {
        return amounts.stream().map(Amount::amount).reduce(ZERO, BigDecimal::add);
    }

    private static void requireRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to) || from.plusDays(400).isBefore(to)) {
            throw new BusinessException(AccountingErrorCode.INVALID_DATE_RANGE);
        }
    }
}
