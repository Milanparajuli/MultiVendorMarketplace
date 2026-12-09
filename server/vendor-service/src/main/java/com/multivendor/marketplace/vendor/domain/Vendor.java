package com.multivendor.marketplace.vendor.domain;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Entity
@Table(name = "vendors")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Vendor extends BaseEntity {

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Column(name = "business_name", nullable = false, length = 150)
    private String businessName;

    @Column(name = "slug", nullable = false, updatable = false, length = 80)
    private String slug;

    @Column(name = "owner_name", nullable = false, length = 120)
    private String ownerName;

    @Column(name = "contact_email", nullable = false, length = 254)
    private String contactEmail;

    @Column(name = "contact_phone", nullable = false, length = 16)
    private String contactPhone;

    @Column(name = "business_address", nullable = false, length = 500)
    private String businessAddress;

    @Column(name = "pickup_address", nullable = false, length = 500)
    private String pickupAddress;

    @Column(name = "registration_number", nullable = false, length = 60)
    private String registrationNumber;

    @Column(name = "tax_number", length = 60)
    private String taxNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private VendorStatus status;

    @Column(name = "status_reason", length = 1000)
    private String statusReason;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "display_name", nullable = false, length = 150)
    private String displayName;

    @Column(name = "logo_url", length = 500)
    private String logoUrl;

    @Column(name = "description", length = 4000)
    private String description;

    @Column(name = "return_policy", length = 4000)
    private String returnPolicy;

    @Column(name = "support_email", length = 254)
    private String supportEmail;

    @Column(name = "support_phone", length = 16)
    private String supportPhone;

    @Getter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "vendor_categories", joinColumns = @JoinColumn(name = "vendor_id"))
    @Column(name = "category_code", nullable = false, length = 60)
    private Set<String> categories = new TreeSet<>();

    public Vendor(UUID ownerUserId, String slug, ApplicationDetails details, Instant now) {
        this.ownerUserId = ownerUserId;
        this.slug = slug;
        this.status = VendorStatus.PENDING_REVIEW;
        this.submittedAt = now;
        this.displayName = details.businessName();
        apply(details);
    }

    public Set<String> getCategories() {
        return Collections.unmodifiableSet(new TreeSet<>(categories));
    }

    public boolean isOwnedBy(UUID userId) {
        return ownerUserId.equals(userId);
    }

    /** Changes the application details; only allowed while the reviewer has asked for more information. */
    public void updateApplication(ApplicationDetails details) {
        if (status != VendorStatus.NEEDS_INFO) {
            throw new BusinessException(VendorErrorCode.APPLICATION_NOT_EDITABLE);
        }
        apply(details);
    }

    public void updateStoreProfile(StoreProfile profile) {
        if (!status.isLive()) {
            throw new BusinessException(VendorErrorCode.VENDOR_NOT_ACTIVE);
        }
        displayName = profile.displayName();
        logoUrl = profile.logoUrl();
        description = profile.description();
        returnPolicy = profile.returnPolicy();
        supportEmail = profile.supportEmail();
        supportPhone = profile.supportPhone();
    }

    /**
     * Moves to {@code target} if the life cycle allows it, recording who decided and why.
     *
     * @return the status before the change
     */
    public VendorStatus transitionTo(VendorStatus target, String reason, UUID decidedBy, Instant now) {
        if (!status.canMoveTo(target)) {
            throw new BusinessException(VendorErrorCode.INVALID_STATUS_TRANSITION,
                    "A vendor in status " + status + " cannot move to " + target);
        }
        VendorStatus previous = status;
        status = target;
        statusReason = reason;
        if (target == VendorStatus.PENDING_REVIEW) {
            submittedAt = now;
            reviewedBy = null;
            reviewedAt = null;
        } else {
            reviewedBy = decidedBy;
            reviewedAt = now;
        }
        return previous;
    }

    private void apply(ApplicationDetails details) {
        businessName = details.businessName();
        ownerName = details.ownerName();
        contactEmail = details.contactEmail();
        contactPhone = details.contactPhone();
        businessAddress = details.businessAddress();
        pickupAddress = details.pickupAddress();
        registrationNumber = details.registrationNumber();
        taxNumber = details.taxNumber();
        categories.clear();
        categories.addAll(details.categories());
    }

    /** What an applicant submits about the business. */
    public record ApplicationDetails(String businessName, String ownerName, String contactEmail, String contactPhone,
                                     String businessAddress, String pickupAddress, String registrationNumber,
                                     String taxNumber, Set<String> categories) {
        public ApplicationDetails {
            categories = Set.copyOf(categories);
        }
    }

    /** The public face of the store. */
    public record StoreProfile(String displayName, String logoUrl, String description, String returnPolicy,
                               String supportEmail, String supportPhone) {
    }
}
