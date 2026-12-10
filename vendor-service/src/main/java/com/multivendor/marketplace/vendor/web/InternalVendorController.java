package com.multivendor.marketplace.vendor.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.domain.VendorRepository;
import com.multivendor.marketplace.vendor.member.MemberStatus;
import com.multivendor.marketplace.vendor.member.VendorMemberRepository;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.InternalMembershipResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.InternalVendorResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Vendor facts for other services (catalog, orders, settlement): is the vendor allowed to sell, and may this
 * user act for it. Not routed by the gateway. Needs a service token with scope {@code vendor.read}.
 */
@RestController
@RequestMapping("/internal/v1/vendors")
@PreAuthorize("hasAuthority('SCOPE_vendor.read')")
@RequiredArgsConstructor
public class InternalVendorController {

    private final VendorRepository vendors;
    private final VendorMemberRepository members;

    /** Vendor id, names, status and whether it may sell. Scope vendor.read. */
    @GetMapping("/{vendorId}")
    @Transactional(readOnly = true)
    public ApiResponse<InternalVendorResponse> get(@PathVariable UUID vendorId) {
        var vendor = vendors.findById(vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
        return ApiResponse.ok(InternalVendorResponse.from(vendor), "Vendor loaded.");
    }

    /**
     * The vendor's active members who hold a permission (the owner holds them all), e.g. who to tell about a new
     * order (MANAGE_ORDERS). Scope vendor.read.
     */
    @GetMapping("/{vendorId}/members")
    @Transactional(readOnly = true)
    public ApiResponse<java.util.List<InternalMembershipResponse>> members(@PathVariable UUID vendorId,
                                                                           @org.springframework.web.bind.annotation.RequestParam
                                                                           com.multivendor.marketplace.vendor.member.VendorPermission permission) {
        if (!vendors.existsById(vendorId)) {
            throw new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND);
        }
        var holders = members.findByVendorIdAndStatusOrderByCreatedAtAsc(vendorId, MemberStatus.ACTIVE).stream()
                .filter(m -> m.getPermissions().contains(permission))
                .map(InternalMembershipResponse::from).toList();
        return ApiResponse.ok(holders, "Members loaded.");
    }

    /** Whether a user is an active member of the vendor, with role and permissions. Scope vendor.read. */
    @GetMapping("/{vendorId}/members/{userId}")
    @Transactional(readOnly = true)
    public ApiResponse<InternalMembershipResponse> membership(@PathVariable UUID vendorId, @PathVariable UUID userId) {
        var member = members.findByVendorIdAndUserIdAndStatus(vendorId, userId, MemberStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(VendorErrorCode.MEMBER_NOT_FOUND));
        return ApiResponse.ok(InternalMembershipResponse.from(member), "Membership loaded.");
    }
}
