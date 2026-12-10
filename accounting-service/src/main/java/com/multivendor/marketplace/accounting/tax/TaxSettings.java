package com.multivendor.marketplace.accounting.tax;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** The marketplace's tax identity and VAT rate (one row per marketplace). */
@Component
public class TaxSettings {

    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;

    public TaxSettings(JdbcClient jdbc, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * @param vatRateBps 1300 = 13%
     * @param invoicePrefix the start of every invoice number, e.g. HB in HB-2082/83-000123
     */
    /**
     * @param cashExpenseLimit a cash payment above this is not tax-deductible (Income Tax Act s.21)
     * @param cashTransactionCap no cash transaction above this (Nepal Rastra Bank)
     */
    public record Settings(String businessName, String businessAddress, String pan, boolean vatRegistered, int vatRateBps,
                           String invoicePrefix, boolean cbmsEnabled, BigDecimal cashExpenseLimit, BigDecimal cashTransactionCap,
                           Instant updatedAt, String updatedBy) {

        /** VAT on a VAT-exclusive amount, half-up to the paisa; zero when not registered. */
        public BigDecimal vatOn(BigDecimal amount) {
            if (!vatRegistered) {
                return BigDecimal.ZERO.setScale(2);
            }
            return amount.multiply(BigDecimal.valueOf(vatRateBps)).divide(BigDecimal.valueOf(10_000), 2, RoundingMode.HALF_UP);
        }

        /** The VAT inside a VAT-inclusive amount (e.g. Rs 113 → Rs 13); zero when not registered. */
        public BigDecimal vatIn(BigDecimal inclusive) {
            if (!vatRegistered) {
                return BigDecimal.ZERO.setScale(2);
            }
            BigDecimal net = inclusive.multiply(BigDecimal.valueOf(10_000))
                    .divide(BigDecimal.valueOf(10_000L + vatRateBps), 2, RoundingMode.HALF_UP);
            return inclusive.subtract(net);
        }
    }

    public Settings current() {
        return jdbc.sql("""
                select business_name, business_address, pan, vat_registered, vat_rate_bps, invoice_prefix, cbms_enabled,
                       cash_expense_limit, cash_transaction_cap, updated_at, updated_by
                from tax_settings where id = 1""").query(Settings.class).single();
    }

    public Settings update(String businessName, String businessAddress, String pan, boolean vatRegistered, int vatRateBps,
                           String invoicePrefix, boolean cbmsEnabled, BigDecimal cashExpenseLimit, BigDecimal cashTransactionCap,
                           String actor) {
        if (vatRegistered && (pan == null || pan.isBlank())) {
            throw new BusinessException(AccountingErrorCode.PAN_REQUIRED);
        }
        Settings before = current();
        jdbc.sql("""
                        update tax_settings set business_name = :name, business_address = :address, pan = :pan, vat_registered = :vat,
                            vat_rate_bps = :rate, invoice_prefix = :prefix, cbms_enabled = :cbms,
                            cash_expense_limit = :cashLimit, cash_transaction_cap = :cashCap, updated_at = :now, updated_by = :actor
                        where id = 1""")
                .param("name", businessName).param("address", businessAddress).param("pan", pan == null || pan.isBlank() ? null : pan)
                .param("vat", vatRegistered).param("rate", vatRateBps).param("prefix", invoicePrefix).param("cbms", cbmsEnabled)
                .param("cashLimit", cashExpenseLimit).param("cashCap", cashTransactionCap)
                .param("now", Timestamp.from(clock.instant())).param("actor", actor).update();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("before", before.pan() + " vat=" + before.vatRegistered() + " rate=" + before.vatRateBps());
        details.put("after", pan + " vat=" + vatRegistered + " rate=" + vatRateBps);
        details.put("cash", before.cashExpenseLimit() + "/" + before.cashTransactionCap() + " -> " + cashExpenseLimit + "/" + cashTransactionCap);
        audit.record("TAX_SETTINGS_CHANGED", "TAX_SETTINGS", 1, details);
        return current();
    }
}
