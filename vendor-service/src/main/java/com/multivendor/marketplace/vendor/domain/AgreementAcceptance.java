package com.multivendor.marketplace.vendor.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** Proof of which version of the vendor agreement was accepted, by whom, when and from where. */
@Entity
@Table(name = "vendor_agreement_acceptances")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AgreementAcceptance extends AppendOnlyRecord {

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Column(name = "agreement_version", nullable = false, updatable = false, length = 40)
    private String agreementVersion;

    @Column(name = "accepted_by", nullable = false, updatable = false)
    private UUID acceptedBy;

    @Column(name = "accepted_at", nullable = false, updatable = false)
    private Instant acceptedAt;

    @Column(name = "accepted_ip", updatable = false, length = 45)
    private String acceptedIp;

    public AgreementAcceptance(UUID vendorId, String agreementVersion, UUID acceptedBy, Instant acceptedAt, String acceptedIp) {
        this.vendorId = vendorId;
        this.agreementVersion = agreementVersion;
        this.acceptedBy = acceptedBy;
        this.acceptedAt = acceptedAt;
        this.acceptedIp = acceptedIp;
    }
}
