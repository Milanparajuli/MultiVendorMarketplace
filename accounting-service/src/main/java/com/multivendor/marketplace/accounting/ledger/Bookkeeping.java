package com.multivendor.marketplace.accounting.ledger;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import com.multivendor.marketplace.accounting.calendar.FiscalCalendar;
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
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What finance staff do to the books: vouchers prepared by one person and approved by another, reversals,
 * closing and reopening periods, closing the fiscal year, and the chart of accounts.
 */
@Service
public class Bookkeeping {

    private final JdbcClient jdbc;
    private final Journal journal;
    private final CashRules cash;
    private final FiscalCalendar calendar;
    private final AuditTrail audit;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;

    public Bookkeeping(JdbcClient jdbc, Journal journal, CashRules cash, FiscalCalendar calendar, AuditTrail audit, JsonMapper json, Clock clock,
                       PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.journal = journal;
        this.cash = cash;
        this.calendar = calendar;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public record VoucherLine(String accountCode, BigDecimal debit, BigDecimal credit, String memo) {
    }

    /** What a person writes on a voucher besides its lines. counterparty and instrumentNo: see {@link Journal.Details}. */
    public record VoucherHeader(Journal.VoucherType type, LocalDate date, String reference, String description, String counterparty,
                                String instrumentNo) {
    }

    /**
     * A manual voucher waits for a second person; nothing reaches the journal until then (guide 15.2). Its type must
     * match its lines, payment and receipt vouchers name the other party, and cash stays within Nepal's limits.
     */
    public UUID prepareVoucher(VoucherHeader h, List<VoucherLine> lines) {
        String actor = CurrentUser.require().id().toString();
        List<Line> journalLines = lines.stream().map(l -> new Line(l.accountCode(), l.debit(), l.credit(), null, null, null, l.memo())).toList();
        Journal.requireBalanced(journalLines);
        if (Journal.typeOf(journalLines) != h.type()) {
            throw new BusinessException(AccountingErrorCode.VOUCHER_TYPE_MISMATCH);
        }
        if ((h.type() == Journal.VoucherType.PV || h.type() == Journal.VoucherType.RV) && (h.counterparty() == null || h.counterparty().isBlank())) {
            throw new BusinessException(AccountingErrorCode.COUNTERPARTY_REQUIRED);
        }
        LocalDate date = h.date();
        return tx.execute(s -> {
            cash.requireWithinCap(journalLines);
            calendar.requireOpen(date);
            for (VoucherLine l : lines) {
                var account = jdbc.sql("select system, active from accounts where code = :c").param("c", l.accountCode())
                        .query((rs, n) -> new boolean[]{rs.getBoolean("system"), rs.getBoolean("active")}).optional()
                        .orElseThrow(() -> new BusinessException(AccountingErrorCode.ACCOUNT_NOT_FOUND));
                if (account[0]) {
                    throw new BusinessException(AccountingErrorCode.SYSTEM_ACCOUNT_LOCKED);
                }
                if (!account[1]) {
                    throw new BusinessException(AccountingErrorCode.ACCOUNT_INACTIVE);
                }
            }
            UUID id = UuidV7.generate();
            Timestamp now = Timestamp.from(clock.instant());
            jdbc.sql("""
                            insert into journal_drafts (id, entry_date, reference, description, lines, status, prepared_by, created_at, updated_at,
                                                        voucher_type, counterparty, instrument_no, cash_over_limit)
                            values (:id, :date, :reference, :description, cast(:lines as jsonb), 'PENDING', :actor, :now, :now,
                                    :type, :counterparty, :instrument, :overLimit)""")
                    .param("id", id).param("date", date).param("reference", h.reference()).param("description", h.description())
                    .param("lines", json.writeValueAsString(lines)).param("actor", actor).param("now", now)
                    .param("type", h.type().name()).param("counterparty", blankToNull(h.counterparty()))
                    .param("instrument", blankToNull(h.instrumentNo())).param("overLimit", cash.overExpenseLimit(h.type(), journalLines)).update();
            audit.record("VOUCHER_PREPARED", "JOURNAL_VOUCHER", id, Map.of("type", h.type().name(), "date", date.toString(),
                    "description", h.description()));
            return id;
        });
    }

    /** Approve (post) or reject a voucher. Never by the person who prepared it. */
    public UUID decideVoucher(UUID draftId, boolean approve, String note) {
        String actor = CurrentUser.require().id().toString();
        return tx.execute(s -> {
            var draft = jdbc.sql("""
                            select entry_date, reference, description, lines::text as lines, status, prepared_by, counterparty, instrument_no
                            from journal_drafts where id = :id for update""").param("id", draftId)
                    .query((rs, n) -> new Object[]{rs.getObject("entry_date", LocalDate.class), rs.getString("reference"),
                            rs.getString("description"), rs.getString("lines"), rs.getString("status"), rs.getString("prepared_by"),
                            rs.getString("counterparty"), rs.getString("instrument_no")})
                    .optional().orElseThrow(() -> new BusinessException(AccountingErrorCode.DRAFT_NOT_FOUND));
            if (!"PENDING".equals(draft[4])) {
                throw new BusinessException(AccountingErrorCode.DRAFT_ALREADY_DECIDED);
            }
            if (actor.equals(draft[5])) {
                throw new BusinessException(AccountingErrorCode.SAME_PERSON);
            }
            UUID entryId = null;
            if (approve) {
                List<VoucherLine> lines = json.readValue((String) draft[3], new TypeReference<List<VoucherLine>>() {
                });
                entryId = journal.post(new Entry((LocalDate) draft[0], Kind.MANUAL, "voucher", draftId.toString(), (String) draft[1],
                        (String) draft[2], lines.stream().map(l -> new Line(l.accountCode(), l.debit(), l.credit(), null, null, null, l.memo())).toList(),
                        (String) draft[5], actor, null, new Journal.Details((String) draft[6], (String) draft[7]))).id();
            }
            jdbc.sql("""
                            update journal_drafts set status = :status, decided_by = :actor, decided_at = :now, decision_note = :note,
                                entry_id = :entry, updated_at = :now, version = version + 1 where id = :id""")
                    .param("status", approve ? "POSTED" : "REJECTED").param("actor", actor).param("now", Timestamp.from(clock.instant()))
                    .param("note", note).param("entry", entryId).param("id", draftId).update();
            audit.record(approve ? "VOUCHER_POSTED" : "VOUCHER_REJECTED", "JOURNAL_VOUCHER", draftId, Map.of("note", note == null ? "" : note));
            return entryId;
        });
    }

    /**
     * Corrects a posted entry by posting its mirror image, dated {@code date} (an open period); the original stays
     * (guide 13.7). Each entry can be reversed once.
     */
    public Journal.Posted reverse(UUID entryId, LocalDate date, String reason) {
        String actor = CurrentUser.require().id().toString();
        return tx.execute(s -> {
            var entry = jdbc.sql("select number, kind from journal_entries where id = :id").param("id", entryId)
                    .query((rs, n) -> new String[]{rs.getString("number"), rs.getString("kind")}).optional()
                    .orElseThrow(() -> new BusinessException(AccountingErrorCode.ENTRY_NOT_FOUND));
            if ("REVERSAL".equals(entry[1]) || "CLOSING".equals(entry[1])) {
                throw new BusinessException(AccountingErrorCode.ENTRY_NOT_REVERSIBLE);
            }
            if (reversed(entryId)) {
                throw new BusinessException(AccountingErrorCode.ENTRY_ALREADY_REVERSED);
            }
            List<Line> mirrored = jdbc.sql("""
                            select a.code, l.debit, l.credit, l.party_type, l.party_id, l.party_name, l.memo
                            from journal_lines l join accounts a on a.id = l.account_id where l.entry_id = :id order by l.line_no""")
                    .param("id", entryId)
                    .query((rs, n) -> new Line(rs.getString("code"), rs.getBigDecimal("credit"), rs.getBigDecimal("debit"), rs.getString("party_type"),
                            rs.getObject("party_id", UUID.class), rs.getString("party_name"), rs.getString("memo"))).list();
            try {
                Journal.Posted posted = journal.post(new Entry(date, Kind.REVERSAL, "reversal", entryId.toString(), entry[0],
                        "Reversal of " + entry[0] + ": " + reason, mirrored, actor, null, entryId));
                audit.record("ENTRY_REVERSED", "JOURNAL_ENTRY", entryId, Map.of("reversal", posted.number(), "reason", reason));
                return posted;
            } catch (DuplicateKeyException ex) {
                throw new BusinessException(AccountingErrorCode.ENTRY_ALREADY_REVERSED);
            }
        });
    }

    private boolean reversed(UUID entryId) {
        return jdbc.sql("select exists (select 1 from journal_entries where reverses_id = :id)").param("id", entryId).query(Boolean.class).single();
    }

    /**
     * Locks a month (guide 14.7): it must have ended, earlier months must be closed, and no voucher may be waiting in it.
     */
    public void closePeriod(UUID periodId) {
        String actor = CurrentUser.require().id().toString();
        tx.executeWithoutResult(s -> {
            FiscalCalendar.Period p = lockPeriod(periodId);
            if (p.closed()) {
                return;
            }
            if (!BsCalendar.nepalDate(clock.instant()).isAfter(p.endsOn())) {
                throw new BusinessException(AccountingErrorCode.PERIOD_NOT_OVER);
            }
            if (jdbc.sql("select exists (select 1 from periods where ends_on < :start and status = 'OPEN')").param("start", p.startsOn())
                    .query(Boolean.class).single()) {
                throw new BusinessException(AccountingErrorCode.EARLIER_PERIOD_OPEN);
            }
            if (jdbc.sql("select exists (select 1 from journal_drafts where status = 'PENDING' and entry_date between :s and :e)")
                    .param("s", p.startsOn()).param("e", p.endsOn()).query(Boolean.class).single()) {
                throw new BusinessException(AccountingErrorCode.VOUCHERS_PENDING);
            }
            setPeriod(periodId, "CLOSED", actor);
            audit.record("PERIOD_CLOSED", "PERIOD", periodId, Map.of("bsMonth", p.bsYear() + "-" + p.bsMonth()));
        });
    }

    /** Reopens the latest closed month of an open fiscal year, with a reason (administrators only; audited). */
    public void reopenPeriod(UUID periodId, String reason) {
        String actor = CurrentUser.require().id().toString();
        tx.executeWithoutResult(s -> {
            FiscalCalendar.Period p = lockPeriod(periodId);
            if (!p.closed()) {
                return;
            }
            if (jdbc.sql("select status from fiscal_years where id = :id").param("id", p.fiscalYearId()).query(String.class).single().equals("CLOSED")) {
                throw new BusinessException(AccountingErrorCode.FISCAL_YEAR_CLOSED);
            }
            if (jdbc.sql("select exists (select 1 from periods where starts_on > :end and status = 'CLOSED')").param("end", p.endsOn())
                    .query(Boolean.class).single()) {
                throw new BusinessException(AccountingErrorCode.LATER_PERIOD_CLOSED);
            }
            setPeriod(periodId, "OPEN", actor);
            audit.record("PERIOD_REOPENED", "PERIOD", periodId, Map.of("reason", reason));
        });
    }

    /**
     * Closes the fiscal year: months 1-11 must be closed and Ashadh (12) must have ended. The year's income and
     * expenses are moved to retained earnings in Ashadh, then Ashadh and the year are locked.
     */
    public void closeFiscalYear(UUID fiscalYearId) {
        String actor = CurrentUser.require().id().toString();
        tx.executeWithoutResult(s -> {
            var year = jdbc.sql("select label, starts_on, ends_on, status from fiscal_years where id = :id for update").param("id", fiscalYearId)
                    .query((rs, n) -> new Object[]{rs.getString("label"), rs.getObject("starts_on", LocalDate.class),
                            rs.getObject("ends_on", LocalDate.class), rs.getString("status")}).optional()
                    .orElseThrow(() -> new BusinessException(AccountingErrorCode.FISCAL_YEAR_NOT_FOUND));
            if ("CLOSED".equals(year[3])) {
                throw new BusinessException(AccountingErrorCode.FISCAL_YEAR_CLOSED);
            }
            if (jdbc.sql("select count(*) from periods where fiscal_year_id = :id and number < 12 and status = 'OPEN'").param("id", fiscalYearId)
                    .query(Integer.class).single() > 0) {
                throw new BusinessException(AccountingErrorCode.EARLIER_PERIOD_OPEN);
            }
            LocalDate end = (LocalDate) year[2];
            if (!BsCalendar.nepalDate(clock.instant()).isAfter(end)) {
                throw new BusinessException(AccountingErrorCode.PERIOD_NOT_OVER);
            }
            List<Object[]> results = jdbc.sql("""
                            select a.code, sum(l.debit - l.credit) as balance
                            from journal_lines l join journal_entries e on e.id = l.entry_id join accounts a on a.id = l.account_id
                            where a.type in ('INCOME', 'EXPENSE') and e.entry_date between :s and :e
                            group by a.code having sum(l.debit - l.credit) <> 0 order by a.code""")
                    .param("s", year[1]).param("e", end)
                    .query((rs, n) -> new Object[]{rs.getString("code"), rs.getBigDecimal("balance")}).list();
            List<Line> lines = new ArrayList<>();
            BigDecimal net = BigDecimal.ZERO;
            for (Object[] r : results) {
                BigDecimal balance = (BigDecimal) r[1];
                net = net.add(balance);
                lines.add(balance.signum() > 0 ? Line.credit((String) r[0], balance) : Line.debit((String) r[0], balance.negate()));
            }
            if (net.signum() != 0) {
                lines.add(net.signum() > 0 ? Line.debit(Accounts.RETAINED_EARNINGS, net) : Line.credit(Accounts.RETAINED_EARNINGS, net.negate()));
            }
            if (lines.size() >= 2) {
                journal.post(new Entry(end, Kind.CLOSING, "fiscal-year-close", fiscalYearId.toString(), (String) year[0],
                        "Year-end close " + year[0] + ": result to retained earnings", lines, actor, null, null));
            }
            jdbc.sql("""
                            update periods set status = 'CLOSED', closed_at = :now, closed_by = :actor, updated_at = :now, version = version + 1
                            where fiscal_year_id = :id and status = 'OPEN'""")
                    .param("now", Timestamp.from(clock.instant())).param("actor", actor).param("id", fiscalYearId).update();
            jdbc.sql("""
                            update fiscal_years set status = 'CLOSED', closed_at = :now, closed_by = :actor, updated_at = :now, version = version + 1
                            where id = :id""")
                    .param("now", Timestamp.from(clock.instant())).param("actor", actor).param("id", fiscalYearId).update();
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("label", year[0]);
            details.put("result", net.negate());
            audit.record("FISCAL_YEAR_CLOSED", "FISCAL_YEAR", fiscalYearId, details);
        });
    }

    /**
     * @param reportGroup the heading it is shown under in the profit and loss statement, e.g. "Office and administrative expenses"
     * @param taxDeductible false for expenses the income tax return adds back (fines, most donations)
     */
    public record AccountChange(String code, String name, String type, String description, String reportGroup, boolean taxDeductible) {
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    /** Adds an account; codes are unique and never reused. Control accounts are seeded, never added by hand. */
    public UUID addAccount(AccountChange a) {
        return tx.execute(s -> {
            UUID id = UuidV7.generate();
            Timestamp now = Timestamp.from(clock.instant());
            try {
                jdbc.sql("""
                                insert into accounts (id, code, name, type, system, active, description, report_group, tax_deductible,
                                                      created_at, updated_at)
                                values (:id, :code, :name, :type, false, true, :description, :group, :deductible, :now, :now)""")
                        .param("id", id).param("code", a.code()).param("name", a.name()).param("type", a.type())
                        .param("group", blankToNull(a.reportGroup())).param("deductible", a.taxDeductible())
                        .param("description", a.description()).param("now", now).update();
            } catch (DuplicateKeyException ex) {
                throw new BusinessException(AccountingErrorCode.ACCOUNT_CODE_TAKEN);
            }
            audit.record("ACCOUNT_ADDED", "ACCOUNT", id, Map.of("code", a.code(), "name", a.name(), "type", a.type()));
            return id;
        });
    }

    /** Renames, closes or reopens an account. Type and code never change once used; control accounts not at all. */
    public void changeAccount(String code, String name, String description, boolean active, String reportGroup, boolean taxDeductible) {
        tx.executeWithoutResult(s -> {
            var account = jdbc.sql("select id, system from accounts where code = :c for update").param("c", code)
                    .query((rs, n) -> new Object[]{rs.getObject("id", UUID.class), rs.getBoolean("system")}).optional()
                    .orElseThrow(() -> new BusinessException(AccountingErrorCode.ACCOUNT_NOT_FOUND));
            if ((boolean) account[1]) {
                throw new BusinessException(AccountingErrorCode.SYSTEM_ACCOUNT_LOCKED);
            }
            if (!active && jdbc.sql("select coalesce(sum(debit - credit), 0) <> 0 from journal_lines where account_id = :id")
                    .param("id", account[0]).query(Boolean.class).single()) {
                throw new BusinessException(AccountingErrorCode.ACCOUNT_HAS_BALANCE);
            }
            jdbc.sql("""
                            update accounts set name = :name, description = :description, active = :active, report_group = :group,
                                tax_deductible = :deductible, updated_at = :now, version = version + 1 where id = :id""")
                    .param("name", name).param("description", description).param("active", active)
                    .param("group", blankToNull(reportGroup)).param("deductible", taxDeductible)
                    .param("now", Timestamp.from(clock.instant())).param("id", account[0]).update();
            audit.record("ACCOUNT_CHANGED", "ACCOUNT", account[0], Map.of("name", name, "active", active, "taxDeductible", taxDeductible));
        });
    }

    /** Points a payment channel (eSewa, Khalti, bank transfer, QR, cash on delivery, payouts) at a cash, bank or wallet account. */
    public void setChannel(String channel, UUID accountId) {
        tx.executeWithoutResult(s -> {
            int changed = jdbc.sql("update channel_accounts set account_id = :a, updated_at = :now where channel = :c")
                    .param("a", accountId).param("now", Timestamp.from(clock.instant())).param("c", channel).update();
            if (changed == 0) {
                throw new BusinessException(AccountingErrorCode.ACCOUNT_NOT_FOUND);
            }
            audit.record("CHANNEL_ACCOUNT_CHANGED", "CHANNEL", channel, Map.of("accountId", accountId));
        });
    }

    private FiscalCalendar.Period lockPeriod(UUID periodId) {
        jdbc.sql("select id from periods where id = :id for update").param("id", periodId).query(UUID.class).optional()
                .orElseThrow(() -> new BusinessException(AccountingErrorCode.PERIOD_NOT_FOUND));
        return calendar.byId(periodId).orElseThrow();
    }

    private void setPeriod(UUID periodId, String status, String actor) {
        boolean closing = "CLOSED".equals(status);
        jdbc.sql("""
                        update periods set status = :status, closed_at = :at, closed_by = :by, updated_at = :now, version = version + 1
                        where id = :id""")
                .param("status", status).param("at", closing ? Timestamp.from(clock.instant()) : null).param("by", closing ? actor : null)
                .param("now", Timestamp.from(clock.instant())).param("id", periodId).update();
    }
}
