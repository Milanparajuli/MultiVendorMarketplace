package com.multivendor.marketplace.vendor.application;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.client.AuthClient;
import com.multivendor.marketplace.vendor.event.VendorEvents;
import com.multivendor.marketplace.vendor.domain.Vendor;
import com.multivendor.marketplace.vendor.domain.VendorRepository;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import com.multivendor.marketplace.vendor.domain.VendorStatusChange;
import com.multivendor.marketplace.vendor.domain.VendorStatusChangeRepository;
import com.multivendor.marketplace.vendor.member.MemberRole;
import com.multivendor.marketplace.vendor.member.MemberStatus;
import com.multivendor.marketplace.vendor.member.VendorAccess;
import com.multivendor.marketplace.vendor.member.VendorMember;
import com.multivendor.marketplace.vendor.member.VendorMemberRepository;
import com.multivendor.marketplace.vendor.payout.PayoutAccountRepository;
import com.multivendor.marketplace.vendor.payout.PayoutAccountStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Marketplace staff decisions on vendors: review applications, suspend, reinstate, terminate.
 *
 * <p>Calls to the auth service are idempotent and ordered so that a failure is always safe: roles are
 * granted before the status changes (a failed grant leaves the vendor unchanged) and revoked after the
 * change is committed (a failed revoke leaves an extra role, which grants no vendor access by itself
 * because access is checked against membership here, and is logged for follow-up).
 */
@Service
public class VendorReviewService {

    private static final Logger log = LoggerFactory.getLogger(VendorReviewService.class);

    private final VendorRepository vendors;
    private final VendorMemberRepository members;
    private final VendorStatusChangeRepository history;
    private final PayoutAccountRepository payoutAccounts;
    private final VendorAccess access;
    private final AuthClient auth;
    private final AuditTrail audit;
    private final VendorEvents events;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    private final com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas;

    public VendorReviewService(VendorRepository vendors, VendorMemberRepository members, VendorStatusChangeRepository history,
                               PayoutAccountRepository payoutAccounts, VendorAccess access, AuthClient auth,
                               AuditTrail audit, VendorEvents events, Clock clock, PlatformTransactionManager transactionManager,
                               com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas) {
        this.quotas = quotas;
        this.vendors = vendors;
        this.members = members;
        this.history = history;
        this.payoutAccounts = payoutAccounts;
        this.access = access;
        this.auth = auth;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    public Vendor review(UUID vendorId, ReviewDecision decision, String reason) {
        if (decision != ReviewDecision.APPROVE && isBlank(reason)) {
            throw BusinessException.invalidField("reason", "NotBlank", "is required when requesting information or rejecting");
        }
        UUID reviewer = CurrentUser.require().id();
        Vendor vendor = readTx.execute(status -> checkReview(vendorId, decision, reviewer));
        if (decision == ReviewDecision.APPROVE) {
            auth.grantRole(vendor.getOwnerUserId(), Role.VENDOR_OWNER);
        }
        return tx.execute(status -> {
            Vendor current = checkReview(vendorId, decision, reviewer);
            change(current, decision.target(), reason, reviewer, "VENDOR_REVIEWED", Map.of("decision", decision.name()));
            return current;
        });
    }

    public Vendor suspend(UUID vendorId, String reason) {
        return tx.execute(status -> {
            Vendor vendor = findAsStaff(vendorId);
            change(vendor, VendorStatus.SUSPENDED, reason, CurrentUser.require().id(), "VENDOR_SUSPENDED", Map.of());
            return vendor;
        });
    }

    public Vendor reinstate(UUID vendorId, String reason) {
        return tx.execute(status -> {
            Vendor vendor = findAsStaff(vendorId);
            change(vendor, VendorStatus.ACTIVE, reason, CurrentUser.require().id(), "VENDOR_REINSTATED", Map.of());
            return vendor;
        });
    }

    /** Ends the relationship: staff are removed and vendor roles revoked. Final settlement happens elsewhere. */
    public Vendor terminate(UUID vendorId, String reason) {
        List<UUID> removedStaff = new ArrayList<>();
        Vendor vendor = tx.execute(status -> {
            Vendor current = findAsStaff(vendorId);
            change(current, VendorStatus.TERMINATED, reason, CurrentUser.require().id(), "VENDOR_TERMINATED", Map.of());
            for (VendorMember member : members.findByVendorIdAndStatusOrderByCreatedAtAsc(vendorId, MemberStatus.ACTIVE)) {
                if (member.getRole() == MemberRole.STAFF) {
                    member.remove();
                    removedStaff.add(member.getUserId());
                }
            }
            return current;
        });
        revokeQuietly(vendor.getOwnerUserId(), Role.VENDOR_OWNER);
        for (UUID staff : removedStaff) {
            if (!members.existsByUserIdAndRoleAndStatus(staff, MemberRole.STAFF, MemberStatus.ACTIVE)) {
                revokeQuietly(staff, Role.VENDOR_STAFF);
            }
        }
        return vendor;
    }

    @Transactional(readOnly = true)
    public Vendor getForStaff(UUID vendorId) {
        return vendors.findById(vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public List<VendorStatusChange> statusHistory(UUID vendorId) {
        getForStaff(vendorId);
        return history.findByVendorIdOrderByOccurredAtAsc(vendorId);
    }

    private Vendor checkReview(UUID vendorId, ReviewDecision decision, UUID reviewer) {
        Vendor vendor = findAsStaff(vendorId);
        if (!vendor.getStatus().canMoveTo(decision.target())) {
            throw new BusinessException(VendorErrorCode.INVALID_STATUS_TRANSITION,
                    "A vendor in status " + vendor.getStatus() + " cannot be reviewed with " + decision);
        }
        if (vendor.isOwnedBy(reviewer)) {
            throw new BusinessException(VendorErrorCode.SELF_REVIEW_FORBIDDEN);
        }
        if (decision == ReviewDecision.APPROVE
                && !payoutAccounts.existsByVendorIdAndStatus(vendorId, PayoutAccountStatus.VERIFIED)) {
            throw new BusinessException(VendorErrorCode.PAYOUT_ACCOUNT_NOT_VERIFIED);
        }
        return vendor;
    }

    /** Loads a vendor for a staff decision; staff may not decide on a vendor they belong to. */
    private Vendor findAsStaff(UUID vendorId) {
        Vendor vendor = vendors.findById(vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
        access.requireNotMember(vendorId, CurrentUser.require().id());
        return vendor;
    }

    private void change(Vendor vendor, VendorStatus target, String reason, UUID actor, String action, Map<String, String> extra) {
        Instant now = clock.instant();
        VendorStatus previous = vendor.transitionTo(target, reason, actor, now);
        // A rejected or terminated store no longer counts towards the plan's store limit.
        if ((target == VendorStatus.REJECTED || target == VendorStatus.TERMINATED)
                && previous != VendorStatus.REJECTED && previous != VendorStatus.TERMINATED) {
            quotas.release(com.multivendor.marketplace.shared.kernel.tenant.Quota.MAX_VENDORS);
        }
        history.save(new VendorStatusChange(vendor.getId(), previous, target, reason, actor.toString(), now));
        Map<String, Object> details = new LinkedHashMap<>(extra);
        details.put("from", previous.name());
        details.put("to", target.name());
        details.put("reason", reason == null ? "" : reason);
        audit.record(action, "VENDOR", vendor.getId(), details);
        events.updated(vendor);
        events.statusChanged(vendor, previous, reason);
    }

    private void revokeQuietly(UUID userId, Role role) {
        try {
            auth.revokeRole(userId, role);
        } catch (RuntimeException ex) {
            log.error("Could not revoke {} from user {} after vendor change; revoke it manually: {}", role, userId, ex.getMessage());
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
