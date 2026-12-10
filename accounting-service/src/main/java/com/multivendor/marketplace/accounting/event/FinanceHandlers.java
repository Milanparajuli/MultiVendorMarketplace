package com.multivendor.marketplace.accounting.event;

import com.multivendor.marketplace.accounting.posting.SettlementPostings;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.function.Consumer;

/** finance-service's settlement facts. */
@Configuration(proxyBeanMethods = false)
public class FinanceHandlers {

    record StatementApproved(UUID statementId, String settlementNumber, UUID vendorId, String vendorName, String vendorPan,
                             String vendorAddress, BigDecimal commission, BigDecimal vat, int vatRateBps, Instant approvedAt) {
    }

    record PayoutRecorded(UUID payoutId, UUID vendorId, String vendorName, String vendorPan, BigDecimal gross, BigDecimal tds,
                          int tdsRateBps, BigDecimal net, String method, String reference, LocalDate paidOn) {
    }

    record PayoutFailed(UUID payoutId, UUID vendorId, String vendorName, BigDecimal gross, BigDecimal tds, BigDecimal net, String method,
                        String reason, Instant failedAt) {
    }

    record Adjustment(UUID adjustmentId, UUID vendorId, String vendorName, String kind, BigDecimal earning, String description, Instant at) {
    }

    @Bean
    EventHandler statementApprovedHandler(SettlementPostings postings, com.multivendor.marketplace.accounting.invoice.Invoices invoices,
                                          JsonMapper json) {
        return handler("finance.statement-approved", event -> {
            StatementApproved s = json.treeToValue(event.payload(), StatementApproved.class);
            postings.statementApproved(s.statementId(), s.settlementNumber(), s.vendorId(), s.vendorName(), s.vat(), s.approvedAt());
            invoices.commission(s.statementId(), s.settlementNumber(), s.vendorId(), s.vendorName(), s.vendorPan(), s.vendorAddress(),
                    s.commission(), s.vat(), s.approvedAt());
        });
    }

    @Bean
    EventHandler payoutRecordedHandler(SettlementPostings postings, com.multivendor.marketplace.accounting.tax.TdsRegister tds,
                                       JsonMapper json) {
        return handler("finance.payout-recorded", event -> {
            PayoutRecorded p = json.treeToValue(event.payload(), PayoutRecorded.class);
            postings.payoutRecorded(p.payoutId(), p.vendorId(), p.vendorName(), p.vendorPan(), p.gross(), p.tds(), p.net(), p.method(),
                    p.reference(), p.paidOn());
            tds.withheld("payout:" + p.payoutId(), "VENDOR", p.vendorId(), p.vendorName(), p.vendorPan(), "ECOMMERCE_SELLER",
                    p.tdsRateBps(), p.gross(), p.tds(), p.paidOn());
        });
    }

    @Bean
    EventHandler payoutFailedHandler(SettlementPostings postings, com.multivendor.marketplace.accounting.tax.TdsRegister tds, JsonMapper json) {
        return handler("finance.payout-failed", event -> {
            PayoutFailed p = json.treeToValue(event.payload(), PayoutFailed.class);
            postings.payoutFailed(p.payoutId(), p.vendorId(), p.vendorName(), p.gross(), p.tds(), p.net(), p.method(), p.reason(), p.failedAt());
            tds.cancelled("payout:" + p.payoutId());
        });
    }

    @Bean
    EventHandler adjustmentRecordedHandler(SettlementPostings postings, JsonMapper json) {
        return handler("finance.adjustment-recorded", event -> {
            Adjustment a = json.treeToValue(event.payload(), Adjustment.class);
            postings.adjustment(a.adjustmentId(), a.vendorId(), a.vendorName(), a.kind(), a.earning(), a.description(), a.at());
        });
    }

    private static EventHandler handler(String type, Consumer<EventEnvelope> body) {
        return OrderMoneyHandlers.handler(type, "finance-service", body);
    }
}
