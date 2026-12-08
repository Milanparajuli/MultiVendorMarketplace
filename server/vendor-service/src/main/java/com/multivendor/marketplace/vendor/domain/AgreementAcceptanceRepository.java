package com.multivendor.marketplace.vendor.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AgreementAcceptanceRepository extends JpaRepository<AgreementAcceptance, UUID> {

    boolean existsByVendorIdAndAgreementVersion(UUID vendorId, String agreementVersion);
}
