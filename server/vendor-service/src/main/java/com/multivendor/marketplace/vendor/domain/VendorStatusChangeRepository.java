package com.multivendor.marketplace.vendor.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface VendorStatusChangeRepository extends JpaRepository<VendorStatusChange, UUID> {

    List<VendorStatusChange> findByVendorIdOrderByOccurredAtAsc(UUID vendorId);
}
