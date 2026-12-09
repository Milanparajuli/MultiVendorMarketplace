package com.multivendor.marketplace.vendor.member;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.client.AuthClient;
import com.multivendor.marketplace.vendor.domain.Vendor;
import com.multivendor.marketplace.vendor.domain.VendorRepository;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The owner manages their team. Same ordering rule as reviews: grant before saving, revoke after committing. */
@Service
public class MemberService {

    private static final Logger log = LoggerFactory.getLogger(MemberService.class);

    private final VendorMemberRepository members;
    private final VendorRepository vendors;
    private final VendorAccess access;
    private final AuthClient auth;
    private final AuditTrail audit;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public MemberService(VendorMemberRepository members, VendorRepository vendors, VendorAccess access,
                         AuthClient auth, AuditTrail audit, PlatformTransactionManager transactionManager) {
        this.members = members;
        this.vendors = vendors;
        this.access = access;
        this.auth = auth;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Transactional(readOnly = true)
    public List<VendorMember> list(UUID vendorId) {
        access.require(vendorId, VendorPermission.MANAGE_STAFF);
        return members.findByVendorIdAndStatusOrderByCreatedAtAsc(vendorId, MemberStatus.ACTIVE);
    }

    public VendorMember addStaff(UUID vendorId, String email, Set<VendorPermission> permissions) {
        // Validate everything local before the auth service is touched.
        VendorMember.requireStaffPermissions(permissions);
        readTx.executeWithoutResult(status -> requireActiveVendorForStaffChange(vendorId));
        AuthClient.AuthUser user = auth.findByEmail(email)
                .orElseThrow(() -> new BusinessException(VendorErrorCode.STAFF_USER_NOT_FOUND));
        if (!user.isActive()) {
            throw new BusinessException(VendorErrorCode.STAFF_USER_NOT_ELIGIBLE);
        }
        readTx.executeWithoutResult(status -> requireNotAlreadyMember(vendorId, user.id()));
        auth.grantRole(user.id(), Role.VENDOR_STAFF);
        return tx.execute(status -> {
            requireActiveVendorForStaffChange(vendorId);
            requireNotAlreadyMember(vendorId, user.id());
            VendorMember member = members.save(VendorMember.staff(vendorId, user.id(), user.email(), permissions,
                    CurrentUser.actorOrSystem()));
            audit.record("VENDOR_STAFF_ADDED", "VENDOR", vendorId,
                    Map.of("memberId", member.getId().toString(), "userId", user.id().toString(), "permissions", permissions.toString()));
            return member;
        });
    }

    @Transactional
    public VendorMember changePermissions(UUID vendorId, UUID memberId, Set<VendorPermission> permissions) {
        access.require(vendorId, VendorPermission.MANAGE_STAFF);
        VendorMember member = findActive(vendorId, memberId);
        member.changePermissions(permissions);
        audit.record("VENDOR_STAFF_PERMISSIONS_CHANGED", "VENDOR", vendorId,
                Map.of("memberId", memberId.toString(), "permissions", permissions.toString()));
        return member;
    }

    public void remove(UUID vendorId, UUID memberId) {
        UUID userId = tx.execute(status -> {
            access.require(vendorId, VendorPermission.MANAGE_STAFF);
            VendorMember member = findActive(vendorId, memberId);
            member.remove();
            audit.record("VENDOR_STAFF_REMOVED", "VENDOR", vendorId, Map.of("memberId", memberId.toString()));
            return member.getUserId();
        });
        if (!members.existsByUserIdAndRoleAndStatus(userId, MemberRole.STAFF, MemberStatus.ACTIVE)) {
            try {
                auth.revokeRole(userId, Role.VENDOR_STAFF);
            } catch (RuntimeException ex) {
                log.error("Could not revoke VENDOR_STAFF from user {}; revoke it manually: {}", userId, ex.getMessage());
            }
        }
    }

    private void requireActiveVendorForStaffChange(UUID vendorId) {
        access.require(vendorId, VendorPermission.MANAGE_STAFF);
        Vendor vendor = vendors.findById(vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
        if (vendor.getStatus() != VendorStatus.ACTIVE) {
            throw new BusinessException(VendorErrorCode.VENDOR_NOT_ACTIVE);
        }
    }

    private void requireNotAlreadyMember(UUID vendorId, UUID userId) {
        if (members.findByVendorIdAndUserIdAndStatus(vendorId, userId, MemberStatus.ACTIVE).isPresent()) {
            throw new BusinessException(VendorErrorCode.MEMBER_ALREADY_EXISTS);
        }
    }

    private VendorMember findActive(UUID vendorId, UUID memberId) {
        return members.findByIdAndVendorId(memberId, vendorId).filter(VendorMember::isActive)
                .orElseThrow(() -> new BusinessException(VendorErrorCode.MEMBER_NOT_FOUND));
    }
}
