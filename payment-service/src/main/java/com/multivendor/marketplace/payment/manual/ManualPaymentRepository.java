package com.multivendor.marketplace.payment.manual;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ManualPaymentRepository extends JpaRepository<ManualPayment, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from ManualPayment m where m.id = :id")
    Optional<ManualPayment> lock(UUID id);

    List<ManualPayment> findByOrderId(UUID orderId);

    long countByOrderIdAndStatus(UUID orderId, ManualPayment.Status status);

    List<ManualPayment> findByOrderIdAndCustomerIdOrderByCreatedAtDesc(UUID orderId, UUID customerId);
}
