package com.multivendor.marketplace.vendor.application;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.client.AuthClient;
import com.multivendor.marketplace.vendor.config.VendorProperties;
import com.multivendor.marketplace.vendor.event.VendorEvents;
import com.multivendor.marketplace.vendor.domain.AgreementAcceptance;
import com.multivendor.marketplace.vendor.domain.AgreementAcceptanceRepository;
import com.multivendor.marketplace.vendor.domain.Vendor;
import com.multivendor.marketplace.vendor.domain.VendorRepository;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import com.multivendor.marketplace.vendor.domain.VendorStatusChange;
import com.multivendor.marketplace.vendor.domain.VendorStatusChangeRepository;
import com.multivendor.marketplace.vendor.member.MemberRole;
import com.multivendor.marketplace.vendor.member.VendorAccess;
import com.multivendor.marketplace.vendor.member.VendorMember;
import com.multivendor.marketplace.vendor.member.VendorMemberRepository;
import com.multivendor.marketplace.vendor.member.VendorPermission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;

/** What applicants and vendor owners do: apply, correct the application, maintain the store profile. */
@Service
public class VendorApplicationService {

    private static final EnumSet<VendorStatus> LIVE = EnumSet.of(VendorStatus.PENDING_REVIEW, VendorStatus.NEEDS_INFO,
            VendorStatus.ACTIVE, VendorStatus.SUSPENDED);

    private final VendorRepository vendors;
    private final VendorMemberRepository members;
    private final AgreementAcceptanceRepository agreements;
    private final VendorStatusChangeRepository history;
    private final VendorAccess access;
    private final AuthClient auth;
    private final VendorProperties properties;
    private final AuditTrail audit;
    private final VendorEvents events;
    private final Clock clock;
    private final TransactionTemplate tx;

    private final com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements;
    private final com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas;

    public VendorApplicationService(VendorRepository vendors, VendorMemberRepository members,
                                    AgreementAcceptanceRepository agreements, VendorStatusChangeRepository history,
                                    VendorAccess access, AuthClient auth, VendorProperties properties,
                                    AuditTrail audit, VendorEvents events, Clock clock, PlatformTransactionManager transactionManager,
                                    com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements, com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas) {
        this.entitlements = entitlements;
        this.quotas = quotas;
        this.vendors = vendors;
        this.members = members;
        this.agreements = agreements;
        this.history = history;
        this.access = access;
        this.auth = auth;
        this.properties = properties;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** Submits a vendor application. The applicant becomes the vendor's owner member. */
    public Vendor apply(Vendor.ApplicationDetails details, String agreementVersion, String clientIp) {
        UUID userId = CurrentUser.require().id();
        // Without MULTI_VENDOR the marketplace sells only through stores its own administrators open.
        if (!entitlements.has(com.multivendor.marketplace.shared.kernel.tenant.Feature.MULTI_VENDOR) && !CurrentUser.require().hasRole(com.multivendor.marketplace.shared.kernel.security.Role.ADMIN)) {
            throw com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements.notInPlan(com.multivendor.marketplace.shared.kernel.tenant.Feature.MULTI_VENDOR);
        }
        if (!properties.agreementVersion().equals(agreementVersion)) {
            throw new BusinessException(VendorErrorCode.AGREEMENT_VERSION_OUTDATED,
                    "Please accept the current vendor agreement (version " + properties.agreementVersion() + ")");
        }
        // Remote call outside the transaction, so no database connection waits on the network.
        AuthClient.AuthUser user = auth.getUser(userId);

        return tx.execute(status -> {
            if (vendors.existsByOwnerUserIdAndStatusIn(userId, LIVE)) {
                throw new BusinessException(VendorErrorCode.APPLICATION_ALREADY_EXISTS);
            }
            quotas.claim(com.multivendor.marketplace.shared.kernel.tenant.Quota.MAX_VENDORS);
            Instant now = clock.instant();
            Vendor vendor = vendors.save(new Vendor(userId, uniqueSlug(details.businessName()), details, now));
            members.save(VendorMember.owner(vendor.getId(), userId, user.email()));
            agreements.save(new AgreementAcceptance(vendor.getId(), agreementVersion, userId, now, clientIp));
            history.save(new VendorStatusChange(vendor.getId(), null, VendorStatus.PENDING_REVIEW, "Application submitted",
                    userId.toString(), now));
            audit.record("VENDOR_APPLICATION_SUBMITTED", "VENDOR", vendor.getId(),
                    Map.of("agreementVersion", agreementVersion, "businessName", vendor.getBusinessName()));
            events.updated(vendor);
            events.statusChanged(vendor, null, null);   // tells the marketplace's reviewers
            return vendor;
        });
    }

    @Transactional(readOnly = true)
    public Vendor getForMember(UUID vendorId) {
        access.requireMember(vendorId);
        return find(vendorId);
    }

    @Transactional
    public Vendor updateApplication(UUID vendorId, Vendor.ApplicationDetails details) {
        requireOwner(vendorId);
        Vendor vendor = find(vendorId);
        vendor.updateApplication(details);
        audit.record("VENDOR_APPLICATION_UPDATED", "VENDOR", vendorId, Map.of());
        return vendor;
    }

    /** Sends a corrected application back to the review queue. */
    @Transactional
    public Vendor resubmit(UUID vendorId) {
        UUID userId = requireOwner(vendorId);
        Vendor vendor = find(vendorId);
        VendorStatus previous = vendor.transitionTo(VendorStatus.PENDING_REVIEW, null, userId, clock.instant());
        history.save(new VendorStatusChange(vendorId, previous, VendorStatus.PENDING_REVIEW, "Application resubmitted",
                userId.toString(), clock.instant()));
        audit.record("VENDOR_APPLICATION_RESUBMITTED", "VENDOR", vendorId, Map.of());
        events.updated(vendor);
        events.statusChanged(vendor, previous, null);
        return vendor;
    }

    @Transactional
    public Vendor updateStoreProfile(UUID vendorId, Vendor.StoreProfile profile) {
        access.require(vendorId, VendorPermission.MANAGE_STORE);
        Vendor vendor = find(vendorId);
        vendor.updateStoreProfile(profile);
        audit.record("STORE_PROFILE_UPDATED", "VENDOR", vendorId, Map.of());
        events.updated(vendor);
        return vendor;
    }

    private UUID requireOwner(UUID vendorId) {
        VendorMember member = access.requireMember(vendorId);
        if (member.getRole() != MemberRole.OWNER) {
            throw new BusinessException(VendorErrorCode.VENDOR_PERMISSION_DENIED);
        }
        return member.getUserId();
    }

    private Vendor find(UUID vendorId) {
        return vendors.findById(vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
    }

    private String uniqueSlug(String businessName) {
        String base = Slugs.from(businessName);
        String candidate = base;
        for (int n = 2; vendors.existsBySlug(candidate); n++) {
            candidate = base + "-" + n;
        }
        return candidate;
    }
}
