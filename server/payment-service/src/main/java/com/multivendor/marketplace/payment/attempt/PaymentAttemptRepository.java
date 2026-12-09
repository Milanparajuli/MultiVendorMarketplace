package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.payment.provider.PaymentProvider;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from PaymentAttempt a where a.id = :id")
    Optional<PaymentAttempt> lock(UUID id);

    @Query("select a from PaymentAttempt a where a.orderId = :orderId and a.status in ('INITIATED', 'PENDING')")
    Optional<PaymentAttempt> findOpen(UUID orderId);

    Optional<PaymentAttempt> findByProviderAndProviderReference(PaymentProvider provider, String providerReference);

    Optional<PaymentAttempt> findByProviderAndProviderTxnIdAndStatus(PaymentProvider provider, String providerTxnId, AttemptStatus status);

    List<PaymentAttempt> findByOrderIdOrderByCreatedAtDesc(UUID orderId);
}
