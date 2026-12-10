package com.multivendor.marketplace.finance.query;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Store money as stores and finance staff read it (guide 12.6). */
@Service
@Transactional(readOnly = true)
public class FinanceQueries {

    private final JdbcClient jdbc;
    private final Clock clock;

    public FinanceQueries(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * @param pending      ordered, not yet delivered (an estimate: price less commission)
     * @param onHold       delivered; waiting for the return window to end or the order to be paid
     * @param eligible     ready for the next settlement
     * @param inSettlement on statements not yet fully paid, after VAT on commission and adjustments
     * @param paid         paid out, before TDS; tdsWithheld of it went to IRD for the store
     * @param balance      everything delivered and not yet paid, as the books show it (negative: the store owes)
     */
    public record Summary(BigDecimal pending, BigDecimal onHold, BigDecimal eligible, BigDecimal openAdjustments, BigDecimal inSettlement,
                          BigDecimal paid, BigDecimal tdsWithheld, BigDecimal balance) {
    }

    public Summary summary(UUID vendorId) {
        Timestamp now = Timestamp.from(clock.instant());
        Map<String, Object> e = jdbc.sql("""
                        select
                          coalesce(sum(goods - commission) filter (where stage = 'PENDING'), 0) as pending,
                          coalesce(sum(goods - commission - returned_goods + returned_commission) filter (where stage = 'DELIVERED'
                              and not (hold_until <= :now and customer_order_id in (select customer_order_id from paid_orders))), 0) as on_hold,
                          coalesce(sum(goods - commission - returned_goods + returned_commission) filter (where stage = 'DELIVERED'
                              and hold_until <= :now and customer_order_id in (select customer_order_id from paid_orders)), 0) as eligible
                        from earnings where vendor_id = :v""").param("v", vendorId).param("now", now).query().singleRow();
        BigDecimal adjustments = one("select coalesce(sum(earning), 0) from adjustments where vendor_id = :v and statement_id is null", vendorId);
        BigDecimal inSettlement = one("""
                select coalesce(sum(gross_payable - paid_gross), 0) from statements
                where vendor_id = :v and status in ('DRAFT', 'PAYABLE', 'PARTLY_PAID', 'HELD') and gross_payable > 0""", vendorId);
        BigDecimal paid = one("select coalesce(sum(gross), 0) from payouts where vendor_id = :v and status = 'PAID'", vendorId);
        BigDecimal tds = one("select coalesce(sum(tds), 0) from payouts where vendor_id = :v and status = 'PAID'", vendorId);
        return new Summary((BigDecimal) e.get("pending"), (BigDecimal) e.get("on_hold"), (BigDecimal) e.get("eligible"), adjustments,
                inSettlement, paid, tds, balances().getOrDefault(vendorId, BigDecimal.ZERO.setScale(2)));
    }

    /**
     * What finance says each store is owed: delivered earnings less returns, plus adjustments, less VAT charged on
     * commission and payouts made. Must equal accounting's store payables (guide 12.7).
     */
    public Map<UUID, BigDecimal> balances() {
        return jdbc.sql("""
                        select vendor_id, sum(amount) as balance from (
                            select vendor_id, goods - commission - returned_goods + returned_commission as amount from earnings
                            where stage in ('DELIVERED', 'IN_SETTLEMENT', 'PAID')
                            union all select vendor_id, earning from adjustments
                            union all select vendor_id, -vat_on_commission from statements where status not in ('DRAFT', 'CANCELLED')
                            union all select vendor_id, -gross from payouts where status = 'PAID'
                        ) m group by vendor_id""")
                .query((rs, n) -> Map.entry(rs.getObject("vendor_id", UUID.class), rs.getBigDecimal("balance"))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public record EarningRow(UUID id, String orderNumber, String stage, BigDecimal goods, BigDecimal commission, BigDecimal returnedGoods,
                             BigDecimal returnedCommission, BigDecimal earning, Instant placedAt, Instant deliveredAt, Instant holdUntil,
                             boolean orderPaid, UUID statementId) {
    }

    private static final String EARNING = """
            select id, order_number, stage, goods, commission, returned_goods, returned_commission,
                   goods - commission - returned_goods + returned_commission as earning, placed_at, delivered_at, hold_until,
                   customer_order_id in (select customer_order_id from paid_orders) as order_paid, statement_id
            from earnings""";

    /** A store's earnings, newest first, optionally one stage; {@code page} of 50. */
    public List<EarningRow> earnings(UUID vendorId, String stage, int page) {
        return jdbc.sql(EARNING + "\nwhere vendor_id = :v and (cast(:stage as varchar) is null or stage = :stage) and stage <> 'CANCELLED'"
                        + "\norder by placed_at desc, id desc limit 51 offset :offset")
                .param("v", vendorId).param("stage", stage).param("offset", page * 50).query(EarningRow.class).list();
    }

    public List<EarningRow> statementEarnings(UUID statementId) {
        return jdbc.sql(EARNING + "\nwhere statement_id = :s order by delivered_at, id").param("s", statementId).query(EarningRow.class).list();
    }

    public record StatementRow(UUID id, UUID settlementId, String settlementNumber, String settlementStatus, Instant cutoff,
                               UUID vendorId, String vendorName, String vendorPan, int orders, BigDecimal sales, BigDecimal commission,
                               BigDecimal adjustmentEarning, BigDecimal adjustmentCommission, int vatRateBps, BigDecimal vatOnCommission,
                               BigDecimal carriedIn, BigDecimal grossPayable, int tdsRateBps, String status, String holdReason,
                               BigDecimal paidGross, String payoutMethod, String payoutAccount, Instant approvedAt) {
    }

    private static final String STATEMENT = """
            select s.id, s.settlement_id, t.number as settlement_number, t.status as settlement_status, t.cutoff, s.vendor_id, s.vendor_name,
                   s.vendor_pan, s.orders, s.sales, s.commission, s.adjustment_earning, s.adjustment_commission, s.vat_rate_bps,
                   s.vat_on_commission, s.carried_in, s.gross_payable, s.tds_rate_bps, s.status, s.hold_reason, s.paid_gross,
                   s.payout_method, s.payout_account, t.approved_at
            from statements s join settlements t on t.id = s.settlement_id""";

    /** A store's approved statements (drafts are finance's working copies), newest first. */
    public List<StatementRow> vendorStatements(UUID vendorId) {
        return jdbc.sql(STATEMENT + "\nwhere s.vendor_id = :v and s.status not in ('DRAFT', 'CANCELLED') order by s.created_at desc limit 100")
                .param("v", vendorId).query(StatementRow.class).list();
    }

    public List<StatementRow> settlementStatements(UUID settlementId) {
        return jdbc.sql(STATEMENT + "\nwhere s.settlement_id = :id order by s.vendor_name").param("id", settlementId).query(StatementRow.class).list();
    }

    /** Statements with money still to pay (or held), oldest first. */
    public List<StatementRow> openStatements() {
        return jdbc.sql(STATEMENT + "\nwhere s.status in ('PAYABLE', 'PARTLY_PAID', 'HELD') order by s.created_at limit 500")
                .query(StatementRow.class).list();
    }

    public Optional<StatementRow> statement(UUID statementId) {
        return jdbc.sql(STATEMENT + "\nwhere s.id = :id").param("id", statementId).query(StatementRow.class).optional();
    }

    public record AdjustmentRow(UUID id, String kind, BigDecimal earning, BigDecimal commission, String description, String createdBy,
                                Instant createdAt) {
    }

    public List<AdjustmentRow> statementAdjustments(UUID statementId) {
        return jdbc.sql("select id, kind, earning, commission, description, created_by, created_at from adjustments where statement_id = :s order by created_at")
                .param("s", statementId).query(AdjustmentRow.class).list();
    }

    public record PayoutRow(UUID id, UUID statementId, BigDecimal gross, BigDecimal tds, BigDecimal net, String method, String reference,
                            LocalDate paidOn, String status, String recordedBy, String failedReason, Instant createdAt) {
    }

    public List<PayoutRow> statementPayouts(UUID statementId) {
        return jdbc.sql("""
                        select id, statement_id, gross, tds, net, method, reference, paid_on, status, recorded_by, failed_reason, created_at
                        from payouts where statement_id = :s order by created_at""").param("s", statementId).query(PayoutRow.class).list();
    }

    public record SettlementRow(UUID id, String number, Instant cutoff, String status, String preparedBy, String approvedBy, Instant approvedAt,
                                Instant createdAt, int statements, BigDecimal grossPayable, BigDecimal paid) {
    }

    private static final String SETTLEMENT = """
            select t.id, t.number, t.cutoff, t.status, t.prepared_by, t.approved_by, t.approved_at, t.created_at,
                   (select count(*) from statements s where s.settlement_id = t.id) as statements,
                   (select coalesce(sum(greatest(gross_payable, 0)), 0) from statements s where s.settlement_id = t.id) as gross_payable,
                   (select coalesce(sum(paid_gross), 0) from statements s where s.settlement_id = t.id) as paid
            from settlements t""";

    public List<SettlementRow> settlements(int page) {
        return jdbc.sql(SETTLEMENT + "\norder by t.created_at desc limit 51 offset :offset").param("offset", page * 50)
                .query(SettlementRow.class).list();
    }

    public Optional<SettlementRow> settlement(UUID id) {
        return jdbc.sql(SETTLEMENT + "\nwhere t.id = :id").param("id", id).query(SettlementRow.class).optional();
    }

    public record TdsRate(LocalDate effectiveFrom, int rateBps, String section, String setBy, Instant createdAt) {
    }

    public List<TdsRate> tdsRates() {
        return jdbc.sql("select effective_from, rate_bps, section, set_by, created_at from tds_rates order by effective_from desc")
                .query(TdsRate.class).list();
    }

    public Optional<String> vendorName(UUID vendorId) {
        return jdbc.sql("select vendor_name from earnings where vendor_id = :v and vendor_name is not null order by placed_at desc limit 1")
                .param("v", vendorId).query(String.class).optional();
    }

    private BigDecimal one(String sql, UUID vendorId) {
        return jdbc.sql(sql).param("v", vendorId).query(BigDecimal.class).single();
    }
}
