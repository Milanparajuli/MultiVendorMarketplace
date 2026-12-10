package com.multivendor.marketplace.accounting.ledger;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.calendar.FiscalCalendar;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Posts balanced entries to the journal: the only writer of journal_entries and journal_lines. Call inside a
 * transaction. One entry per source (type + id), so a repeated event or request posts nothing twice; the database
 * also refuses unbalanced entries, edits and deletes, and entries in closed periods.
 */
@Component
public class Journal {

    private final JdbcClient jdbc;
    private final FiscalCalendar calendar;
    private final DocumentNumbers numbers;
    private final CashRules cash;
    private final Clock clock;

    public Journal(JdbcClient jdbc, FiscalCalendar calendar, DocumentNumbers numbers, CashRules cash, Clock clock) {
        this.jdbc = jdbc;
        this.calendar = calendar;
        this.numbers = numbers;
        this.cash = cash;
        this.clock = clock;
    }

    public enum Kind { AUTO, MANUAL, REVERSAL, CLOSING }

    /**
     * Nepal's voucher types, each numbered in its own series per fiscal year: Payment (cash, bank or wallet
     * credited), Receipt (debited), Contra (only cash, bank and wallet accounts: deposits, withdrawals, transfers)
     * and Journal (none, or both with other accounts).
     */
    public enum VoucherType {
        JV("Journal voucher"), PV("Payment voucher"), RV("Receipt voucher"), CV("Contra voucher");

        private final String title;

        VoucherType(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }

        /** The series in document_sequences; journal vouchers keep the series they had before the other types existed. */
        String series() {
            return this == JV ? "JOURNAL" : name();
        }
    }

    /** The type the lines make; a person's voucher must be prepared as this type. */
    public static VoucherType typeOf(List<Line> lines) {
        boolean moneyIn = false;
        boolean moneyOut = false;
        boolean other = false;
        for (Line l : lines) {
            if (l.zero()) {
                continue;
            }
            if (!CashRules.isMoney(l.accountCode())) {
                other = true;
            } else if (l.debit().signum() > 0) {
                moneyIn = true;
            } else {
                moneyOut = true;
            }
        }
        if (!other && moneyIn && moneyOut) {
            return VoucherType.CV;
        }
        if (moneyOut && !moneyIn) {
            return VoucherType.PV;
        }
        if (moneyIn && !moneyOut) {
            return VoucherType.RV;
        }
        return VoucherType.JV;
    }

    /** Printed on payment and receipt vouchers: whom the money went to or came from, and the cheque or transfer number. */
    public record Details(String counterparty, String instrumentNo) {
        public static final Details NONE = new Details(null, null);
    }

    /**
     * One side of an entry. Exactly one of debit and credit is positive; zero lines are dropped before posting.
     *
     * @param partyType VENDOR (a store), CUSTOMER (a customer order) or SUPPLIER, for the sub-ledger of control accounts
     */
    public record Line(String accountCode, BigDecimal debit, BigDecimal credit, String partyType, UUID partyId, String partyName,
                       String memo) {

        public static Line debit(String account, BigDecimal amount) {
            return new Line(account, amount, BigDecimal.ZERO, null, null, null, null);
        }

        public static Line credit(String account, BigDecimal amount) {
            return new Line(account, BigDecimal.ZERO, amount, null, null, null, null);
        }

        public Line party(String type, UUID id, String name) {
            return new Line(accountCode, debit, credit, type, id, name, memo);
        }

        public Line memo(String text) {
            return new Line(accountCode, debit, credit, partyType, partyId, partyName, text);
        }

        boolean zero() {
            return debit.signum() == 0 && credit.signum() == 0;
        }
    }

    public record Entry(LocalDate date, Kind kind, String sourceType, String sourceId, String reference, String description,
                        List<Line> lines, String preparedBy, String approvedBy, UUID reversesId, Details details) {

        public Entry(LocalDate date, Kind kind, String sourceType, String sourceId, String reference, String description,
                     List<Line> lines, String preparedBy, String approvedBy, UUID reversesId) {
            this(date, kind, sourceType, sourceId, reference, description, lines, preparedBy, approvedBy, reversesId, Details.NONE);
        }

        public static Entry auto(LocalDate date, String sourceType, Object sourceId, String reference, String description, List<Line> lines) {
            return new Entry(date, Kind.AUTO, sourceType, sourceId.toString(), reference, description, lines, "system", null, null);
        }
    }

    public record Posted(UUID id, String number, boolean created) {
    }

    record AccountRef(UUID id, String code, boolean system, boolean active) {
    }

    /**
     * Automatic entries book into the first open period from their date; manual, reversal and closing entries need
     * their own period open.
     */
    public Posted post(Entry e) {
        var existing = jdbc.sql("select id, number from journal_entries where source_type = :t and source_id = :s")
                .param("t", e.sourceType()).param("s", e.sourceId())
                .query((rs, n) -> new Posted(rs.getObject("id", UUID.class), rs.getString("number"), false)).optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        List<Line> lines = e.lines().stream().filter(l -> !l.zero()).toList();
        requireBalanced(lines);
        FiscalCalendar.Period period = e.kind() == Kind.AUTO ? calendar.openPeriodFor(e.date()) : calendar.requireOpen(e.date());
        LocalDate date = e.date().isBefore(period.startsOn()) ? period.startsOn() : e.date();
        Map<String, AccountRef> accounts = accounts(lines);
        if (e.kind() == Kind.MANUAL) {
            for (AccountRef a : accounts.values()) {
                if (a.system()) {
                    throw new BusinessException(AccountingErrorCode.SYSTEM_ACCOUNT_LOCKED);
                }
                if (!a.active()) {
                    throw new BusinessException(AccountingErrorCode.ACCOUNT_INACTIVE);
                }
            }
        }
        UUID id = UuidV7.generate();
        VoucherType type = typeOf(lines);
        String number = type.name() + "-" + period.fiscalLabel() + "-" + "%06d".formatted(numbers.next(type.series(), period.fiscalLabel()));
        Details details = e.details() == null ? Details.NONE : e.details();
        jdbc.sql("""
                        insert into journal_entries (id, number, entry_date, period_id, kind, source_type, source_id, reference, description,
                                                     reverses_id, prepared_by, approved_by, posted_at, voucher_type, counterparty,
                                                     instrument_no, cash_over_limit)
                        values (:id, :number, :date, :period, :kind, :sourceType, :sourceId, :reference, :description, :reverses,
                                :preparedBy, :approvedBy, :now, :type, :counterparty, :instrument, :overLimit)""")
                .param("type", type.name()).param("counterparty", details.counterparty()).param("instrument", details.instrumentNo())
                .param("overLimit", cash.overExpenseLimit(type, lines))
                .param("id", id).param("number", number).param("date", date).param("period", period.id()).param("kind", e.kind().name())
                .param("sourceType", e.sourceType()).param("sourceId", e.sourceId()).param("reference", e.reference())
                .param("description", e.description()).param("reverses", e.reversesId()).param("preparedBy", e.preparedBy())
                .param("approvedBy", e.approvedBy()).param("now", Timestamp.from(clock.instant())).update();
        int no = 1;
        for (Line l : lines) {
            jdbc.sql("""
                            insert into journal_lines (id, entry_id, line_no, account_id, debit, credit, party_type, party_id, party_name, memo)
                            values (:id, :entry, :no, :account, :debit, :credit, :partyType, :partyId, :partyName, :memo)""")
                    .param("id", UuidV7.generate()).param("entry", id).param("no", no++).param("account", accounts.get(l.accountCode()).id())
                    .param("debit", l.debit()).param("credit", l.credit()).param("partyType", l.partyType()).param("partyId", l.partyId())
                    .param("partyName", l.partyName()).param("memo", l.memo()).update();
        }
        return new Posted(id, number, true);
    }

    public static void requireBalanced(List<Line> lines) {
        BigDecimal debit = BigDecimal.ZERO;
        BigDecimal credit = BigDecimal.ZERO;
        int used = 0;
        for (Line l : lines) {
            if (l.debit().signum() < 0 || l.credit().signum() < 0 || (l.debit().signum() > 0 && l.credit().signum() > 0)) {
                throw new BusinessException(AccountingErrorCode.ENTRY_NOT_BALANCED);
            }
            if (!l.zero()) {
                used++;
            }
            debit = debit.add(l.debit());
            credit = credit.add(l.credit());
        }
        if (used < 2 || debit.compareTo(credit) != 0) {
            throw new BusinessException(AccountingErrorCode.ENTRY_NOT_BALANCED);
        }
    }

    private Map<String, AccountRef> accounts(List<Line> lines) {
        List<String> codes = new ArrayList<>(lines.stream().map(Line::accountCode).distinct().toList());
        Map<String, AccountRef> found = jdbc.sql("select id, code, system, active from accounts where code in (:codes)").param("codes", codes)
                .query(AccountRef.class).list().stream().collect(Collectors.toMap(AccountRef::code, a -> a));
        if (found.size() != codes.size()) {
            throw new BusinessException(AccountingErrorCode.ACCOUNT_NOT_FOUND);
        }
        return found;
    }
}
