package com.multivendor.marketplace.vendor.payout;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayoutAccountRepository extends JpaRepository<PayoutAccount, UUID> {

    Optional<PayoutAccount> findByIdAndVendorId(UUID id, UUID vendorId);

    Optional<PayoutAccount> findByVendorIdAndStatus(UUID vendorId, PayoutAccountStatus status);

    boolean existsByVendorIdAndStatus(UUID vendorId, PayoutAccountStatus status);

    List<PayoutAccount> findByVendorIdOrderByCreatedAtDesc(UUID vendorId);
}
