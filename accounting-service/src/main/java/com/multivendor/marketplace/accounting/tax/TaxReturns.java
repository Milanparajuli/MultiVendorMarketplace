package com.multivendor.marketplace.accounting.tax;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.calendar.FiscalCalendar;
import com.multivendor.marketplace.accounting.ledger.Journal;
import com.multivendor.marketplace.accounting.ledger.Journal.Entry;
import com.multivendor.marketplace.accounting.ledger.Journal.Kind;
import com.multivendor.marketplace.accounting.ledger.Journal.Line;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.multivendor.marketplace.accounting.ledger.Accounts.*;

/**
 * The monthly VAT return (output VAT on the Sales Book less input VAT on the Purchase Book) and depositing VAT and
 * TDS with IRD; both are due by the 25th of the following BS month.
 */
@Service
public class TaxReturns {

    private final JdbcClient jdbc;
    private final FiscalCalendar calendar;
    private final Journal journal;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public TaxReturns(JdbcClient jdbc, FiscalCalendar calendar, Journal journal, AuditTrail audit, Clock clock,
                      PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.calendar = calendar;
        this.journal = journal;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * @param outputVat    VAT on the month's invoices less credit notes
     * @param inputVat     VAT on the month's purchase bills
     * @param payable      what the return shows as due (negative: carried forward as a credit)
     * @param tdsWithheld  TDS withheld in the month, still to deposit (tdsDeposited already deposited)
     */
    public record VatReturn(UUID periodId, LocalDate from, LocalDate to, LocalDate dueOn, BigDecimal outputVat, BigDecimal inputVat,
                            BigDecimal payable, BigDecimal vatDeposited, BigDecimal tdsWithheld, BigDecimal tdsDeposited) {
    }

    public VatReturn vatReturn(UUID periodId) {
        FiscalCalendar.Period p = calendar.byId(periodId).orElseThrow(() -> new BusinessException(AccountingErrorCode.PERIOD_NOT_FOUND));
        BigDecimal output = jdbc.sql("""
                        select coalesce(sum(case when kind = 'CREDIT_NOTE' then -vat_amount else vat_amount end), 0) from invoices
                        where issue_date between :s and :e and status = 'ACTIVE'""")
                .param("s", p.startsOn()).param("e", p.endsOn()).query(BigDecimal.class).single();
        BigDecimal input = jdbc.sql("select coalesce(sum(vat_amount), 0) from bills where bill_date between :s and :e")
                .param("s", p.startsOn()).param("e", p.endsOn()).query(BigDecimal.class).single();
        return new VatReturn(periodId, p.startsOn(), p.endsOn(), dueOn(p), output, input, output.subtract(input),
                deposited("VAT", periodId), withheld(p, false), withheld(p, true));
    }

    /**
     * Records a deposit with IRD (bank voucher / challan): VAT up to what the period's return shows still due, or all
     * of the period's TDS not yet deposited. The bank account pays it.
     */
    public UUID deposit(String kind, UUID periodId, BigDecimal amount, String challan, LocalDate depositedOn, String bankAccount) {
        String actor = CurrentUser.require().id().toString();
        try {
            return tx.execute(s -> {
                FiscalCalendar.Period p = calendar.byId(periodId).orElseThrow(() -> new BusinessException(AccountingErrorCode.PERIOD_NOT_FOUND));
                if (!jdbc.sql("select exists (select 1 from accounts where code = :c and active and code like '11%')").param("c", bankAccount)
                        .query(Boolean.class).single()) {
                    throw new BusinessException(AccountingErrorCode.PAYMENT_ACCOUNT_INVALID);
                }
                BigDecimal due = "VAT".equals(kind) ? vatReturn(periodId).payable().subtract(deposited("VAT", periodId)) : withheld(p, false);
                if (due.signum() <= 0) {
                    throw new BusinessException(AccountingErrorCode.NOTHING_TO_DEPOSIT);
                }
                if (amount.compareTo(due) > 0 || ("TDS".equals(kind) && amount.compareTo(due) != 0)) {
                    throw new BusinessException(AccountingErrorCode.DEPOSIT_EXCEEDS_DUE);
                }
                UUID id = UuidV7.generate();
                List<Line> lines = "VAT".equals(kind)
                        ? vatLines(amount, bankAccount, p)
                        : List.of(Line.debit(TDS_PAYABLE, amount), Line.credit(bankAccount, amount));
                UUID entry = journal.post(new Entry(depositedOn, Kind.AUTO, "tax.deposited", id.toString(), challan,
                        kind + " deposited for " + p.bsYear() + "-" + "%02d".formatted(p.bsMonth()) + ", challan " + challan, lines, actor, null, null)).id();
                jdbc.sql("""
                                insert into tax_deposits (id, kind, period_id, amount, challan, deposited_on, entry_id, recorded_by, created_at)
                                values (:id, :kind, :period, :amount, :challan, :on, :entry, :actor, :now)""")
                        .param("id", id).param("kind", kind).param("period", periodId).param("amount", amount).param("challan", challan)
                        .param("on", depositedOn).param("entry", entry).param("actor", actor).param("now", Timestamp.from(clock.instant())).update();
                if ("TDS".equals(kind)) {
                    jdbc.sql("""
                                    update tds_entries set deposit_id = :d where status = 'WITHHELD' and deposit_id is null
                                    and deducted_on between :s and :e""")
                            .param("d", id).param("s", p.startsOn()).param("e", p.endsOn()).update();
                }
                audit.record("TAX_DEPOSITED", "TAX_DEPOSIT", id, Map.of("kind", kind, "amount", amount, "challan", challan));
                return id;
            });
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(AccountingErrorCode.CHALLAN_TAKEN);
        }
    }

    /** VAT paid is output VAT settled: the month's input VAT is set off against it in the same entry. */
    private List<Line> vatLines(BigDecimal amount, String bankAccount, FiscalCalendar.Period p) {
        BigDecimal input = jdbc.sql("select coalesce(sum(vat_amount), 0) from bills where bill_date between :s and :e")
                .param("s", p.startsOn()).param("e", p.endsOn()).query(BigDecimal.class).single();
        BigDecimal offset = deposited("VAT", p.id()).signum() > 0 ? BigDecimal.ZERO : input;
        return List.of(Line.debit(VAT_PAYABLE, amount.add(offset)), Line.credit(VAT_RECEIVABLE, offset).memo("Input VAT set off"),
                Line.credit(bankAccount, amount));
    }

    private BigDecimal deposited(String kind, UUID periodId) {
        return jdbc.sql("select coalesce(sum(amount), 0) from tax_deposits where kind = :k and period_id = :p").param("k", kind)
                .param("p", periodId).query(BigDecimal.class).single();
    }

    private BigDecimal withheld(FiscalCalendar.Period p, boolean deposited) {
        return jdbc.sql("""
                        select coalesce(sum(tds), 0) from tds_entries where status = 'WITHHELD' and deducted_on between :s and :e
                        and (deposit_id is not null) = :deposited""")
                .param("s", p.startsOn()).param("e", p.endsOn()).param("deposited", deposited).query(BigDecimal.class).single();
    }

    /** The 25th of the following BS month. */
    private static LocalDate dueOn(FiscalCalendar.Period p) {
        int month = p.bsMonth() == 12 ? 1 : p.bsMonth() + 1;
        int year = p.bsMonth() == 12 ? p.bsYear() + 1 : p.bsYear();
        return com.multivendor.marketplace.accounting.calendar.BsCalendar.toAd(
                new com.multivendor.marketplace.accounting.calendar.BsCalendar.BsDate(year, month, 25));
    }
}
