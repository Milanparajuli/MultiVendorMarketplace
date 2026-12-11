package com.multivendor.marketplace.finance.settlement;

import com.multivendor.marketplace.finance.FinanceErrorCode;
import com.multivendor.marketplace.finance.client.AccountingClient;
import com.multivendor.marketplace.finance.client.VendorPayoutClient;
import com.multivendor.marketplace.finance.config.FinanceProperties;
import com.multivendor.marketplace.finance.event.FinanceEvents;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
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
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Settlement and payout (guide 12): one person prepares a run from what is eligible, a second approves it, and
 * payouts are recorded against each store's statement with TDS withheld. Nothing approved is ever edited:
 * corrections are adjustments in a later statement.
 */
@Service
public class Settlements {

    static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final JdbcClient jdbc;
    private final VendorPayoutClient vendors;
    private final AccountingClient accounting;
    private final FinanceProperties properties;
    private final FinanceEvents events;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public Settlements(JdbcClient jdbc, VendorPayoutClient vendors, AccountingClient accounting, FinanceProperties properties,
                       FinanceEvents events, AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.vendors = vendors;
        this.accounting = accounting;
        this.properties = properties;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    private static final String ELIGIBLE = """
            stage = 'DELIVERED' and hold_until <= :cutoff
            and customer_order_id in (select customer_order_id from paid_orders)""";

    /**
     * Prepares a settlement of everything eligible now (guide 12.2): delivered, paid, return window over. Each store's
     * earnings and open adjustments are locked to its statement, so they can never be paid twice. Stores that are not
     * active, have no verified payout account, or changed it recently get a proposed hold.
     */
    public UUID prepare() {
        String actor = CurrentUser.require().id().toString();
        Instant cutoff = clock.instant();
        List<UUID> vendorIds = jdbc.sql("""
                        select vendor_id from earnings where %s
                        union select vendor_id from adjustments where statement_id is null""".formatted(ELIGIBLE))
                .param("cutoff", Timestamp.from(cutoff)).query(UUID.class).list();
        if (jdbc.sql("select exists (select 1 from settlements where status = 'DRAFT')").query(Boolean.class).single()) {
            throw new BusinessException(FinanceErrorCode.SETTLEMENT_IN_PROGRESS);
        }
        if (vendorIds.isEmpty()) {
            throw new BusinessException(FinanceErrorCode.NOTHING_TO_SETTLE);
        }
        // Remote facts first: no call is made inside the transaction.
        AccountingClient.TaxProfile tax = InternalResponses.data(accounting.taxProfile());
        Map<UUID, VendorPayoutClient.PayoutProfile> profiles = new LinkedHashMap<>();
        for (UUID vendorId : vendorIds) {
            profiles.put(vendorId, InternalResponses.data(vendors.profile(vendorId)));
        }
        int tdsRate = tdsRateOn(LocalDate.ofInstant(cutoff, NEPAL));
        try {
            return tx.execute(s -> {
                UUID settlementId = UuidV7.generate();
                Timestamp now = Timestamp.from(clock.instant());
                String number = com.multivendor.marketplace.shared.kernel.time.FiscalReference.next(clock, candidate ->
                        jdbc.sql("select exists (select 1 from settlements where number = :n)").param("n", candidate).query(Boolean.class).single());
                jdbc.sql("""
                                insert into settlements (id, number, cutoff, status, prepared_by, created_at, updated_at)
                                values (:id, :number, :cutoff, 'DRAFT', :actor, :now, :now)""")
                        .param("id", settlementId).param("number", number).param("cutoff", Timestamp.from(cutoff)).param("actor", actor)
                        .param("now", now).update();
                int statements = 0;
                for (UUID vendorId : vendorIds) {
                    if (statement(settlementId, vendorId, cutoff, profiles.get(vendorId), tax, tdsRate, now)) {
                        statements++;
                    }
                }
                if (statements == 0) {
                    throw new BusinessException(FinanceErrorCode.NOTHING_TO_SETTLE);
                }
                audit.record("SETTLEMENT_PREPARED", "SETTLEMENT", settlementId, Map.of("number", number, "statements", statements));
                return settlementId;
            });
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(FinanceErrorCode.SETTLEMENT_IN_PROGRESS);
        }
    }

    private boolean statement(UUID settlementId, UUID vendorId, Instant cutoff, VendorPayoutClient.PayoutProfile profile,
                              AccountingClient.TaxProfile tax, int tdsRate, Timestamp now) {
        UUID statementId = UuidV7.generate();
        List<BigDecimal[]> sales = jdbc.sql("""
                        update earnings set stage = 'IN_SETTLEMENT', statement_id = :statement, updated_at = :now, version = version + 1
                        where vendor_id = :vendor and %s
                        returning goods - returned_goods as goods, commission - returned_commission as commission""".formatted(ELIGIBLE))
                .param("statement", statementId).param("now", now).param("vendor", vendorId).param("cutoff", Timestamp.from(cutoff))
                .query((rs, n) -> new BigDecimal[]{rs.getBigDecimal("goods"), rs.getBigDecimal("commission")}).list();
        List<BigDecimal[]> adjustments = jdbc.sql("""
                        update adjustments set statement_id = :statement where vendor_id = :vendor and statement_id is null
                        returning earning, commission""")
                .param("statement", statementId).param("vendor", vendorId)
                .query((rs, n) -> new BigDecimal[]{rs.getBigDecimal("earning"), rs.getBigDecimal("commission")}).list();
        if (sales.isEmpty() && adjustments.isEmpty()) {
            return false;
        }
        BigDecimal goods = sum(sales, 0);
        BigDecimal commission = sum(sales, 1);
        BigDecimal adjustmentEarning = sum(adjustments, 0);
        BigDecimal adjustmentCommission = sum(adjustments, 1);
        int vatRate = tax.vatRegistered() ? tax.vatRateBps() : 0;
        BigDecimal vat = commission.add(adjustmentCommission).multiply(BigDecimal.valueOf(vatRate))
                .divide(BigDecimal.valueOf(10_000), 2, RoundingMode.HALF_UP);
        BigDecimal carried = jdbc.sql("select amount from vendor_carry where vendor_id = :v").param("v", vendorId).query(BigDecimal.class)
                .optional().orElse(ZERO);
        BigDecimal gross = goods.subtract(commission).add(adjustmentEarning).subtract(vat).add(carried);
        var account = profile.account();
        jdbc.sql("""
                        insert into statements (id, settlement_id, vendor_id, vendor_name, vendor_pan, vendor_address, orders, sales, commission,
                                                adjustment_earning, adjustment_commission, vat_rate_bps, vat_on_commission, carried_in, gross_payable,
                                                tds_rate_bps, status, hold_reason, payout_method, payout_account, created_at, updated_at)
                        values (:id, :settlement, :vendor, :name, :pan, :address, :orders, :sales, :commission, :adjE, :adjC, :vatRate, :vat,
                                :carried, :gross, :tdsRate, 'DRAFT', :hold, :method, :account, :now, :now)""")
                .param("id", statementId).param("settlement", settlementId).param("vendor", vendorId).param("name", profile.businessName())
                .param("pan", profile.pan()).param("address", profile.businessAddress()).param("orders", sales.size()).param("sales", goods)
                .param("commission", commission).param("adjE", adjustmentEarning).param("adjC", adjustmentCommission).param("vatRate", vatRate)
                .param("vat", vat).param("carried", carried).param("gross", gross).param("tdsRate", tdsRate)
                .param("hold", gross.signum() > 0 ? holdReason(profile) : null)
                .param("method", account == null ? null : account.method())
                .param("account", account == null ? null : account.accountName() + " · " + account.maskedNumber()
                        + (account.bankName() == null ? "" : " · " + account.bankName()))
                .param("now", now).update();
        return true;
    }

    /** Why a store should not be paid yet (guide 12.5, 12.9), or null. */
    String holdReason(VendorPayoutClient.PayoutProfile p) {
        if (!"ACTIVE".equals(p.status())) {
            return "Store is " + p.status().toLowerCase() + ".";
        }
        if (p.account() == null) {
            return "No verified payout account.";
        }
        if (p.changePending()) {
            return "A new payout account is waiting for verification.";
        }
        if (p.accountVerifiedAt() != null && p.accountVerifiedAt().isAfter(clock.instant().minus(properties.payoutAccountCoolOff()))) {
            return "Payout account changed recently; confirm it with the store before paying.";
        }
        return null;
    }

    /** A second person approves (guide 12.4): statements become payable, held, or nothing to pay; accounting is told. */
    public void approve(UUID settlementId) {
        String actor = CurrentUser.require().id().toString();
        tx.executeWithoutResult(s -> {
            String[] settlement = lockDraft(settlementId);
            if (actor.equals(settlement[1])) {
                throw new BusinessException(FinanceErrorCode.SAME_PERSON);
            }
            Instant now = clock.instant();
            Timestamp ts = Timestamp.from(now);
            List<Map<String, Object>> statements = jdbc.sql("""
                            select id, vendor_id, vendor_name, vendor_pan, vendor_address, commission + adjustment_commission as commission,
                                   vat_on_commission, vat_rate_bps, gross_payable, hold_reason
                            from statements where settlement_id = :id order by vendor_id""")
                    .param("id", settlementId).query().listOfRows();
            for (Map<String, Object> st : statements) {
                BigDecimal gross = (BigDecimal) st.get("gross_payable");
                String status = gross.signum() <= 0 ? "NOTHING_TO_PAY" : st.get("hold_reason") != null ? "HELD" : "PAYABLE";
                UUID statementId = (UUID) st.get("id");
                UUID vendorId = (UUID) st.get("vendor_id");
                jdbc.sql("update statements set status = :status, updated_at = :now, version = version + 1 where id = :id")
                        .param("status", status).param("now", ts).param("id", statementId).update();
                jdbc.sql("""
                                insert into vendor_carry (vendor_id, amount, updated_at) values (:v, :amount, :now)
                                on conflict (vendor_id) do update set amount = excluded.amount, updated_at = excluded.updated_at""")
                        .param("v", vendorId).param("amount", gross.signum() < 0 ? gross : ZERO).param("now", ts).update();
                if (gross.signum() <= 0) {
                    markPaid(statementId, ts);
                }
                BigDecimal commission = (BigDecimal) st.get("commission");
                BigDecimal vat = (BigDecimal) st.get("vat_on_commission");
                if (commission.signum() != 0 || vat.signum() != 0) {
                    events.statementApproved(new FinanceEvents.StatementApproved(statementId, settlement[0], vendorId,
                            (String) st.get("vendor_name"), (String) st.get("vendor_pan"), (String) st.get("vendor_address"), commission, vat,
                            (Integer) st.get("vat_rate_bps"), now));
                }
            }
            jdbc.sql("""
                            update settlements set status = 'APPROVED', approved_by = :actor, approved_at = :now, updated_at = :now,
                                version = version + 1 where id = :id""")
                    .param("actor", actor).param("now", ts).param("id", settlementId).update();
            audit.record("SETTLEMENT_APPROVED", "SETTLEMENT", settlementId, Map.of("number", settlement[0]));
        });
    }

    /** Cancels a prepared settlement: its earnings and adjustments are free for the next one. */
    public void cancel(UUID settlementId) {
        CurrentUser.require();
        tx.executeWithoutResult(s -> {
            String[] settlement = lockDraft(settlementId);
            Timestamp now = Timestamp.from(clock.instant());
            jdbc.sql("""
                            update earnings set stage = 'DELIVERED', statement_id = null, updated_at = :now, version = version + 1
                            where statement_id in (select id from statements where settlement_id = :id)""")
                    .param("now", now).param("id", settlementId).update();
            jdbc.sql("update adjustments set statement_id = null where statement_id in (select id from statements where settlement_id = :id)")
                    .param("id", settlementId).update();
            jdbc.sql("update statements set status = 'CANCELLED', updated_at = :now, version = version + 1 where settlement_id = :id")
                    .param("now", now).param("id", settlementId).update();
            jdbc.sql("update settlements set status = 'CANCELLED', updated_at = :now, version = version + 1 where id = :id")
                    .param("now", now).param("id", settlementId).update();
            audit.record("SETTLEMENT_CANCELLED", "SETTLEMENT", settlementId, Map.of("number", settlement[0]));
        });
    }

    /** Stops payouts on a statement, with the reason the store will see. */
    public void hold(UUID statementId, String reason) {
        CurrentUser.require();
        tx.executeWithoutResult(s -> {
            String status = lockStatement(statementId).status();
            if (!"PAYABLE".equals(status) && !"PARTLY_PAID".equals(status)) {
                throw new BusinessException(FinanceErrorCode.STATEMENT_NOT_PAYABLE);
            }
            jdbc.sql("update statements set status = 'HELD', hold_reason = :r, updated_at = :now, version = version + 1 where id = :id")
                    .param("r", reason).param("now", Timestamp.from(clock.instant())).param("id", statementId).update();
            audit.record("STATEMENT_HELD", "STATEMENT", statementId, Map.of("reason", reason));
        });
    }

    public void release(UUID statementId, String note) {
        CurrentUser.require();
        tx.executeWithoutResult(s -> {
            StatementRow st = lockStatement(statementId);
            if (!"HELD".equals(st.status())) {
                throw new BusinessException(FinanceErrorCode.STATEMENT_NOT_HELD);
            }
            jdbc.sql("update statements set status = :status, hold_reason = null, updated_at = :now, version = version + 1 where id = :id")
                    .param("status", st.paidGross().signum() > 0 ? "PARTLY_PAID" : "PAYABLE").param("now", Timestamp.from(clock.instant()))
                    .param("id", statementId).update();
            audit.record("STATEMENT_RELEASED", "STATEMENT", statementId, Map.of("note", note == null ? "" : note));
        });
    }

    record StatementRow(UUID id, UUID vendorId, String vendorName, String vendorPan, String status, BigDecimal grossPayable,
                        BigDecimal paidGross, int tdsRateBps, String payoutMethod, Instant approvedAt) {
    }

    /**
     * Records money sent to a store (guide 12.4): all or part of what is left on its statement. TDS at the statement's
     * rate is withheld from it: net = gross − TDS is what reached the store.
     */
    public UUID recordPayout(UUID statementId, BigDecimal gross, String method, String reference, LocalDate paidOn) {
        String actor = CurrentUser.require().id().toString();
        try {
            return tx.execute(s -> {
                StatementRow st = lockStatement(statementId);
                if (!"PAYABLE".equals(st.status()) && !"PARTLY_PAID".equals(st.status())) {
                    throw new BusinessException(FinanceErrorCode.STATEMENT_NOT_PAYABLE);
                }
                BigDecimal left = st.grossPayable().subtract(st.paidGross());
                if (gross.compareTo(left) > 0) {
                    throw new BusinessException(FinanceErrorCode.PAYOUT_EXCEEDS_BALANCE);
                }
                LocalDate today = LocalDate.ofInstant(clock.instant(), NEPAL);
                if (paidOn.isAfter(today) || paidOn.isBefore(LocalDate.ofInstant(st.approvedAt(), NEPAL))) {
                    throw new BusinessException(FinanceErrorCode.PAYOUT_DATE_INVALID);
                }
                BigDecimal tds = gross.multiply(BigDecimal.valueOf(st.tdsRateBps())).divide(BigDecimal.valueOf(10_000), 2, RoundingMode.HALF_UP);
                UUID payoutId = UuidV7.generate();
                Timestamp now = Timestamp.from(clock.instant());
                String channel = method;
                jdbc.sql("""
                                insert into payouts (id, statement_id, vendor_id, gross, tds, net, method, reference, paid_on, status, recorded_by,
                                                     created_at, updated_at)
                                values (:id, :statement, :vendor, :gross, :tds, :net, :method, :reference, :paidOn, 'PAID', :actor, :now, :now)""")
                        .param("id", payoutId).param("statement", statementId).param("vendor", st.vendorId()).param("gross", gross)
                        .param("tds", tds).param("net", gross.subtract(tds)).param("method", channel).param("reference", reference)
                        .param("paidOn", paidOn).param("actor", actor).param("now", now).update();
                boolean full = gross.compareTo(left) == 0;
                jdbc.sql("""
                                update statements set paid_gross = paid_gross + :gross, status = :status, updated_at = :now, version = version + 1
                                where id = :id""")
                        .param("gross", gross).param("status", full ? "PAID" : "PARTLY_PAID").param("now", now).param("id", statementId).update();
                if (full) {
                    markPaid(statementId, now);
                }
                events.payoutRecorded(new FinanceEvents.PayoutRecorded(payoutId, statementId, st.vendorId(), st.vendorName(), st.vendorPan(),
                        gross, tds, st.tdsRateBps(), gross.subtract(tds), channel, reference, paidOn));
                audit.record("PAYOUT_RECORDED", "PAYOUT", payoutId, Map.of("statementId", statementId, "gross", gross, "tds", tds,
                        "reference", reference));
                return payoutId;
            });
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(FinanceErrorCode.PAYOUT_REFERENCE_TAKEN);
        }
    }

    /** The transfer bounced (guide 12.5): the amount is owed to the store again and accounting reverses it. */
    public void failPayout(UUID payoutId, String reason) {
        String actor = CurrentUser.require().id().toString();
        tx.executeWithoutResult(s -> {
            var payout = jdbc.sql("select statement_id, vendor_id, gross, tds, net, method, status from payouts where id = :id for update")
                    .param("id", payoutId).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> new BusinessException(FinanceErrorCode.PAYOUT_NOT_FOUND));
            if ("FAILED".equals(payout.get("status"))) {
                throw new BusinessException(FinanceErrorCode.PAYOUT_ALREADY_FAILED);
            }
            UUID statementId = (UUID) payout.get("statement_id");
            StatementRow st = lockStatement(statementId);
            BigDecimal gross = (BigDecimal) payout.get("gross");
            Instant now = clock.instant();
            Timestamp ts = Timestamp.from(now);
            jdbc.sql("""
                            update payouts set status = 'FAILED', failed_reason = :reason, failed_by = :actor, failed_at = :now, updated_at = :now,
                                version = version + 1 where id = :id""")
                    .param("reason", reason).param("actor", actor).param("now", ts).param("id", payoutId).update();
            BigDecimal paid = st.paidGross().subtract(gross);
            String status = "HELD".equals(st.status()) ? "HELD" : paid.signum() > 0 ? "PARTLY_PAID" : "PAYABLE";
            jdbc.sql("update statements set paid_gross = :paid, status = :status, updated_at = :now, version = version + 1 where id = :id")
                    .param("paid", paid).param("status", status).param("now", ts).param("id", statementId).update();
            jdbc.sql("update earnings set stage = 'IN_SETTLEMENT', updated_at = :now, version = version + 1 where statement_id = :id and stage = 'PAID'")
                    .param("now", ts).param("id", statementId).update();
            events.payoutFailed(new FinanceEvents.PayoutFailed(payoutId, st.vendorId(), st.vendorName(), gross, (BigDecimal) payout.get("tds"),
                    (BigDecimal) payout.get("net"), (String) payout.get("method"), reason, now));
            audit.record("PAYOUT_FAILED", "PAYOUT", payoutId, Map.of("reason", reason));
        });
    }

    /** A penalty (negative) or correction (either sign) to what a store is owed, settled in its next statement. */
    public UUID adjust(UUID vendorId, String vendorName, String kind, BigDecimal earning, String description) {
        String actor = CurrentUser.require().id().toString();
        return tx.execute(s -> {
            UUID id = UuidV7.generate();
            Instant now = clock.instant();
            jdbc.sql("""
                            insert into adjustments (id, vendor_id, vendor_name, kind, earning, commission, source_id, description, created_by, created_at)
                            values (:id, :vendor, :name, :kind, :earning, 0, :source, :description, :actor, :now)""")
                    .param("id", id).param("vendor", vendorId).param("name", vendorName).param("kind", kind).param("earning", earning)
                    .param("source", "manual:" + id).param("description", description).param("actor", actor).param("now", Timestamp.from(now))
                    .update();
            events.adjustmentRecorded(new FinanceEvents.AdjustmentRecorded(id, vendorId, vendorName, kind, earning, description, now));
            audit.record("ADJUSTMENT_RECORDED", "ADJUSTMENT", id, Map.of("vendorId", vendorId, "kind", kind, "earning", earning));
            return id;
        });
    }

    /** The TDS rate in force on a day (guide: Income Tax Act s.95A; set by finance as the law changes). */
    public int tdsRateOn(LocalDate day) {
        return jdbc.sql("select rate_bps from tds_rates where effective_from <= :d order by effective_from desc limit 1")
                .param("d", day).query(Integer.class).optional().orElse(0);
    }

    /** A new TDS rate from a date (today or later: rates already applied are never changed). */
    public void setTdsRate(LocalDate from, int rateBps, String section) {
        String actor = CurrentUser.require().id().toString();
        if (from.isBefore(LocalDate.ofInstant(clock.instant(), NEPAL))) {
            throw new BusinessException(FinanceErrorCode.TDS_RATE_IN_USE);
        }
        try {
            tx.executeWithoutResult(s -> {
                jdbc.sql("insert into tds_rates (effective_from, rate_bps, section, set_by, created_at) values (:d, :r, :s, :a, :now)")
                        .param("d", from).param("r", rateBps).param("s", section).param("a", actor).param("now", Timestamp.from(clock.instant()))
                        .update();
                audit.record("TDS_RATE_SET", "TDS_RATE", from.toString(), Map.of("rateBps", rateBps, "section", section));
            });
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(FinanceErrorCode.TDS_RATE_DATE_TAKEN);
        }
    }

    private void markPaid(UUID statementId, Timestamp now) {
        jdbc.sql("update earnings set stage = 'PAID', updated_at = :now, version = version + 1 where statement_id = :id and stage = 'IN_SETTLEMENT'")
                .param("now", now).param("id", statementId).update();
    }

    private String[] lockDraft(UUID settlementId) {
        var row = jdbc.sql("select number, prepared_by, status from settlements where id = :id for update").param("id", settlementId)
                .query((rs, n) -> new String[]{rs.getString("number"), rs.getString("prepared_by"), rs.getString("status")}).optional()
                .orElseThrow(() -> new BusinessException(FinanceErrorCode.SETTLEMENT_NOT_FOUND));
        if (!"DRAFT".equals(row[2])) {
            throw new BusinessException(FinanceErrorCode.SETTLEMENT_NOT_DRAFT);
        }
        return row;
    }

    private StatementRow lockStatement(UUID statementId) {
        return jdbc.sql("""
                        select s.id, s.vendor_id, s.vendor_name, s.vendor_pan, s.status, s.gross_payable, s.paid_gross, s.tds_rate_bps,
                               s.payout_method, t.approved_at
                        from statements s join settlements t on t.id = s.settlement_id where s.id = :id for update of s""")
                .param("id", statementId).query(StatementRow.class).optional()
                .orElseThrow(() -> new BusinessException(FinanceErrorCode.STATEMENT_NOT_FOUND));
    }

    private static BigDecimal sum(List<BigDecimal[]> rows, int column) {
        return rows.stream().map(r -> r[column]).reduce(ZERO, BigDecimal::add);
    }
}
