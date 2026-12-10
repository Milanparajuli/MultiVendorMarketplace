package com.multivendor.marketplace.finance.event;

import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** What accounting books from settlement (docs/architecture/finance-and-accounting.md). Inside the business transaction. */
@Component
public class FinanceEvents {

    public static final String STATEMENT_APPROVED = "finance.statement-approved";
    public static final String PAYOUT_RECORDED = "finance.payout-recorded";
    public static final String PAYOUT_FAILED = "finance.payout-failed";
    public static final String ADJUSTMENT_RECORDED = "finance.adjustment-recorded";

    private final OutboxPublisher outbox;

    public FinanceEvents(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    /**
     * A store's statement was approved. commission is what the commission invoice (or, if negative, credit note) is
     * for, excluding VAT; vat is charged to the store from its payable.
     */
    public record StatementApproved(UUID statementId, String settlementNumber, UUID vendorId, String vendorName, String vendorPan,
                                    String vendorAddress, BigDecimal commission, BigDecimal vat, int vatRateBps, Instant approvedAt) {
    }

    public record PayoutRecorded(UUID payoutId, UUID statementId, UUID vendorId, String vendorName, String vendorPan, BigDecimal gross,
                                 BigDecimal tds, int tdsRateBps, BigDecimal net, String method, String reference, LocalDate paidOn) {
    }

    public record PayoutFailed(UUID payoutId, UUID vendorId, String vendorName, BigDecimal gross, BigDecimal tds, BigDecimal net,
                               String method, String reason, Instant failedAt) {
    }

    /** earning: signed change to what the store is owed (a penalty is negative). */
    public record AdjustmentRecorded(UUID adjustmentId, UUID vendorId, String vendorName, String kind, BigDecimal earning,
                                     String description, Instant at) {
    }

    public void statementApproved(StatementApproved e) {
        outbox.publish(STATEMENT_APPROVED, e.statementId(), e);
    }

    public void payoutRecorded(PayoutRecorded e) {
        outbox.publish(PAYOUT_RECORDED, e.payoutId(), e);
    }

    public void payoutFailed(PayoutFailed e) {
        outbox.publish(PAYOUT_FAILED, e.payoutId(), e);
    }

    public void adjustmentRecorded(AdjustmentRecorded e) {
        outbox.publish(ADJUSTMENT_RECORDED, e.adjustmentId(), e);
    }
}
