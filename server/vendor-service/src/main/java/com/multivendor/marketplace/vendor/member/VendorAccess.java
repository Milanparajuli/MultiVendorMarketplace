package com.multivendor.marketplace.vendor.member;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Vendor-level authorization. Access to a vendor's data comes from active membership in this service's
 * database, never from token roles alone. Non-members get "not found", so vendor ids cannot be probed.
 */
@Component
@RequiredArgsConstructor
public class VendorAccess {

    private final VendorMemberRepository members;

    public VendorMember requireMember(UUID vendorId) {
        UUID userId = CurrentUser.require().id();
        return members.findByVendorIdAndUserIdAndStatus(vendorId, userId, MemberStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
    }

    public VendorMember require(UUID vendorId, VendorPermission permission) {
        VendorMember member = requireMember(vendorId);
        if (!member.has(permission)) {
            throw new BusinessException(VendorErrorCode.VENDOR_PERMISSION_DENIED);
        }
        return member;
    }

    /** Marketplace staff must not review, verify or otherwise decide on a vendor they belong to. */
    public void requireNotMember(UUID vendorId, UUID staffUserId) {
        if (members.findByVendorIdAndUserIdAndStatus(vendorId, staffUserId, MemberStatus.ACTIVE).isPresent()) {
            throw new BusinessException(VendorErrorCode.SELF_REVIEW_FORBIDDEN);
        }
    }
}
