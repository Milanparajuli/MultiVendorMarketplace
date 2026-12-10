package com.multivendor.marketplace.vendor.query;

import com.multivendor.marketplace.vendor.domain.VendorStatus;
import com.multivendor.marketplace.vendor.member.MemberRole;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Flat projections read by MyBatis for listings. No entity state, no lazy loading. */
public final class VendorRows {

    private VendorRows() {
    }

    /** A row of the back-office vendor list. */
    public record VendorSummaryRow(UUID id, String businessName, String slug, String ownerName, String contactEmail,
                                   VendorStatus status, Instant submittedAt, Instant reviewedAt, Instant createdAt) {
    }

    /** A row of the public store directory. */
    public record StoreRow(UUID id, String slug, String displayName, String logoUrl, String description,
                           List<String> categories, Instant createdAt) {
    }

    /** One vendor the current user belongs to, with what they may do there. */
    public record MembershipRow(UUID vendorId, String businessName, String displayName, String slug, VendorStatus status,
                                MemberRole role, List<String> permissions) {
    }
}
