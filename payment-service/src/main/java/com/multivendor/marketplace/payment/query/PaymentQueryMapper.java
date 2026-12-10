package com.multivendor.marketplace.payment.query;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only queries returning flat records. SQL in {@code resources/mapper/PaymentQueryMapper.xml}. */
@Mapper
public interface PaymentQueryMapper {

    /** Newest first, keyset on (created_at, id). Every filter is optional. */
    List<AttemptRow> attempts(@Param("status") String status, @Param("provider") String provider, @Param("needsReview") Boolean needsReview,
                              @Param("orderId") UUID orderId, @Param("beforeAt") Instant beforeAt, @Param("beforeId") UUID beforeId,
                              @Param("limit") int limit);

    record AttemptRow(UUID id, UUID orderId, String orderNumber, UUID customerId, String provider, BigDecimal amount, String status,
                      BigDecimal paidAmount, String providerTxnId, String providerStatus, boolean ambiguous, boolean needsReview,
                      String reviewReason, Instant expiresAt, Instant nextCheckAt, Instant paidAt, Instant createdAt) {
    }

    /** Manual payments, newest first (keyset on created_at, id); {@code status=SUBMITTED} is the queue to check. */
    List<ManualRow> manualPayments(@Param("status") String status, @Param("method") String method, @Param("orderId") UUID orderId,
                                   @Param("beforeAt") Instant beforeAt, @Param("beforeId") UUID beforeId, @Param("limit") int limit);

    record ManualRow(UUID id, UUID orderId, String orderNumber, UUID customerId, String method, BigDecimal claimedAmount, String reference,
                     Instant paidAt, String payerName, String proofUrl, String status, BigDecimal verifiedAmount, boolean recordedByStaff,
                     UUID recordedBy, Instant createdAt, Instant decidedAt) {
    }
}
