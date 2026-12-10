package com.multivendor.marketplace.accounting.query;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Journal entries, vouchers, accounts and the calendar as the back office lists them. */
@Service
@Transactional(readOnly = true)
public class JournalQueries {

    private final JdbcClient jdbc;

    public JournalQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record EntryRow(UUID id, String number, LocalDate entryDate, String kind, String sourceType, String reference,
                           String description, BigDecimal amount, String preparedBy, String approvedBy, UUID reversesId,
                           UUID reversedBy, Instant postedAt, String voucherType, String counterparty, String instrumentNo,
                           boolean cashOverLimit) {
    }

    public record LineRow(int lineNo, String accountCode, String accountName, BigDecimal debit, BigDecimal credit, String partyType,
                          UUID partyId, String partyName, String memo) {
    }

    private static final String ENTRY = """
            select e.id, e.number, e.entry_date, e.kind, e.source_type, e.reference, e.description,
                   (select sum(debit) from journal_lines where entry_id = e.id) as amount, e.prepared_by, e.approved_by, e.reverses_id,
                   (select r.id from journal_entries r where r.reverses_id = e.id) as reversed_by, e.posted_at,
                   e.voucher_type, e.counterparty, e.instrument_no, e.cash_over_limit
            from journal_entries e""";

    /** What to list; null fields do not filter. */
    public record EntryFilter(LocalDate from, LocalDate to, String kind, String voucherType, boolean cashOverLimitOnly, String text) {
    }

    /**
     * Entries dated in the range, newest first (the day book); {@code text} matches the number, reference, party or
     * description.
     */
    public List<EntryRow> entries(EntryFilter f, int page, int size) {
        String text = f.text();
        return jdbc.sql(ENTRY + "\n" + """
                         where e.entry_date between :from and :to and (cast(:kind as varchar) is null or e.kind = :kind)
                           and (cast(:type as varchar) is null or e.voucher_type = :type) and (not :overLimit or e.cash_over_limit)
                           and (cast(:text as varchar) is null or e.number ilike :like or e.reference ilike :like or e.description ilike :like
                                or e.counterparty ilike :like)
                         order by e.entry_date desc, e.number desc limit :limit offset :offset""")
                .param("from", f.from()).param("to", f.to()).param("kind", f.kind()).param("type", f.voucherType())
                .param("overLimit", f.cashOverLimitOnly()).param("text", text)
                .param("like", text == null ? null : "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%")
                .param("limit", size + 1).param("offset", page * size).query(EntryRow.class).list();
    }

    public Optional<EntryRow> entry(UUID id) {
        return jdbc.sql(ENTRY + "\nwhere e.id = :id").param("id", id).query(EntryRow.class).optional();
    }

    public List<LineRow> lines(UUID entryId) {
        return jdbc.sql("""
                        select l.line_no, a.code as account_code, a.name as account_name, l.debit, l.credit, l.party_type, l.party_id,
                               l.party_name, l.memo
                        from journal_lines l join accounts a on a.id = l.account_id where l.entry_id = :id order by l.line_no""")
                .param("id", entryId).query(LineRow.class).list();
    }

    public record VoucherRow(UUID id, LocalDate entryDate, String reference, String description, String lines, String status,
                             String preparedBy, String decidedBy, Instant decidedAt, String decisionNote, UUID entryId, Instant createdAt,
                             String voucherType, String counterparty, String instrumentNo, boolean cashOverLimit) {
    }

    public List<VoucherRow> vouchers(String status, int page, int size) {
        return jdbc.sql("""
                        select id, entry_date, reference, description, lines::text as lines, status, prepared_by, decided_by, decided_at,
                               decision_note, entry_id, created_at, voucher_type, counterparty, instrument_no, cash_over_limit
                        from journal_drafts where (cast(:status as varchar) is null or status = :status)
                        order by created_at desc limit :limit offset :offset""")
                .param("status", status).param("limit", size + 1).param("offset", page * size).query(VoucherRow.class).list();
    }

    public record AccountRow(UUID id, String code, String name, String type, boolean system, boolean active, String description,
                             BigDecimal balance, String reportGroup, boolean taxDeductible) {
    }

    public List<AccountRow> accounts() {
        return jdbc.sql("""
                select a.id, a.code, a.name, a.type, a.system, a.active, a.description,
                       coalesce((select sum(debit - credit) from journal_lines where account_id = a.id), 0) as balance,
                       a.report_group, a.tax_deductible
                from accounts a order by a.code""").query(AccountRow.class).list();
    }

    public record PeriodRow(UUID id, UUID fiscalYearId, String fiscalLabel, String fiscalStatus, int number, int bsYear, int bsMonth,
                            LocalDate startsOn, LocalDate endsOn, String status, Instant closedAt, String closedBy, long entries) {
    }

    public List<PeriodRow> periods() {
        return jdbc.sql("""
                select p.id, p.fiscal_year_id, f.label as fiscal_label, f.status as fiscal_status, p.number, p.bs_year, p.bs_month,
                       p.starts_on, p.ends_on, p.status, p.closed_at, p.closed_by,
                       (select count(*) from journal_entries e where e.period_id = p.id) as entries
                from periods p join fiscal_years f on f.id = p.fiscal_year_id order by p.starts_on desc""").query(PeriodRow.class).list();
    }

    public record ChannelRow(String channel, String accountCode, String accountName) {
    }

    public List<ChannelRow> channels() {
        return jdbc.sql("""
                select c.channel, a.code as account_code, a.name as account_name from channel_accounts c join accounts a on a.id = c.account_id
                order by c.channel""").query(ChannelRow.class).list();
    }

    public UUID accountId(String code) {
        return jdbc.sql("select id from accounts where code = :c and type = 'ASSET' and code like '11%' and active").param("c", code)
                .query(UUID.class).optional().orElseThrow(() -> new BusinessException(AccountingErrorCode.ACCOUNT_NOT_FOUND));
    }
}
