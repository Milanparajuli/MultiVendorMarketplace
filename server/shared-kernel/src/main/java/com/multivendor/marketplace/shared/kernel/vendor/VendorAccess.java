package com.multivendor.marketplace.shared.kernel.vendor;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.vendor.VendorDirectoryClient.Membership;
import com.multivendor.marketplace.shared.kernel.vendor.VendorDirectoryClient.VendorInfo;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;

import java.util.Optional;
import java.util.UUID;

/**
 * Answers "may the signed-in user act for this vendor?" for services that hold vendor-owned data (catalog,
 * inventory, orders, finance). Asks vendor-service on every call, never a cache or token claims, so removing a
 * team member takes effect immediately. Needs scope {@code vendor.read}.
 *
 * <p>Someone who is not a member is told the vendor does not exist (404), so ids cannot be probed.
 * Must not be called inside a database transaction.
 */
public class VendorAccess {

    private final VendorDirectoryClient client;

    public VendorAccess(VendorDirectoryClient client) {
        this.client = client;
    }

    /** The signed-in user's id, after checking they hold {@code permission} for the vendor. */
    public UUID require(UUID vendorId, String permission) {
        UUID userId = CurrentUser.require().id();
        Membership membership = membership(vendorId, userId)
                .orElseThrow(() -> new BusinessException(VendorAccessErrorCode.VENDOR_NOT_FOUND));
        if (!membership.permissions().contains(permission)) {
            throw new BusinessException(VendorAccessErrorCode.VENDOR_PERMISSION_DENIED);
        }
        return userId;
    }

    /** Like {@link #require} and also checks the vendor may currently sell. */
    public UUID requireActive(UUID vendorId, String permission) {
        UUID userId = require(vendorId, permission);
        if (!vendor(vendorId).sellable()) {
            throw new BusinessException(VendorAccessErrorCode.VENDOR_NOT_ACTIVE);
        }
        return userId;
    }

    /** Separation of duties: staff decisions about a vendor are refused to its own members. */
    public void requireNotMember(UUID vendorId) {
        if (membership(vendorId, CurrentUser.require().id()).isPresent()) {
            throw new BusinessException(VendorAccessErrorCode.CONFLICT_OF_INTEREST);
        }
    }

    public VendorInfo vendor(UUID vendorId) {
        try {
            return InternalResponses.data(client.vendor(vendorId));
        } catch (BusinessException ex) {
            if ("VENDOR_NOT_FOUND".equals(ex.getErrorCode().code())) {
                throw new BusinessException(VendorAccessErrorCode.VENDOR_NOT_FOUND);
            }
            throw ex;
        }
    }

    private Optional<Membership> membership(UUID vendorId, UUID userId) {
        try {
            return Optional.of(InternalResponses.data(client.membership(vendorId, userId)));
        } catch (BusinessException ex) {
            String code = ex.getErrorCode().code();
            if ("MEMBER_NOT_FOUND".equals(code) || "VENDOR_NOT_FOUND".equals(code)) {
                return Optional.empty();
            }
            throw ex;
        }
    }
}
