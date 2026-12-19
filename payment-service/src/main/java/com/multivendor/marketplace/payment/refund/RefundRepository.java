package com.multivendor.marketplace.payment.refund;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Refund r where r.id = :id")
    Optional<Refund> lock(UUID id);

    @Query("select coalesce(sum(r.amount), 0) from Refund r where (r.attemptId = :paymentId or r.manualPaymentId = :paymentId) and r.status = 'APPROVED'")
    BigDecimal approvedFor(UUID paymentId);

    /** Refunds of a payment that are owed or waiting for approval. */
    @Query("select coalesce(sum(r.amount), 0) from Refund r where (r.attemptId = :paymentId or r.manualPaymentId = :paymentId) and r.status in ('DUE', 'REQUESTED')")
    BigDecimal openFor(UUID paymentId);

    List<Refund> findTop200ByStatusOrderByCreatedAt(Refund.Status status);

    List<Refund> findByOrderIdOrderByCreatedAtDesc(UUID orderId);
}
