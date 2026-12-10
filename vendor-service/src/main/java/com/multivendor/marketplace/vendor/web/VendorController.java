package com.multivendor.marketplace.vendor.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.vendor.application.VendorApplicationService;
import com.multivendor.marketplace.vendor.query.VendorQueryService;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.ApplicationRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.ApplyRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.MembershipResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.StoreProfileRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.VendorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Applicants and vendor teams. Access is decided per vendor by membership, not by token roles. */
@RestController
@RequestMapping("/api/v1/vendors")
@RequiredArgsConstructor
public class VendorController {

    private final VendorApplicationService applications;
    private final VendorQueryService queries;

    /** Apply to become a vendor. One open application or active store per account. Must accept the current agreement version. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<VendorResponse>> apply(@Valid @RequestBody ApplyRequest body, HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        var vendor = applications.apply(body.application().toDetails(), body.agreementVersion(),
                ip == null || ip.length() <= 45 ? ip : ip.substring(0, 45));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(VendorResponse.from(vendor), "Application submitted; we will review it shortly."));
    }

    /** Vendors the signed-in user belongs to, with role and permissions. */
    @GetMapping("/mine")
    public ApiResponse<List<MembershipResponse>> mine() {
        return ApiResponse.ok(queries.myMemberships().stream().map(MembershipResponse::from).toList(), "Vendors loaded.");
    }

    /** A vendor the signed-in user belongs to. Others get VENDOR_NOT_FOUND. */
    @GetMapping("/{vendorId}")
    public ApiResponse<VendorResponse> get(@PathVariable UUID vendorId) {
        return ApiResponse.ok(VendorResponse.from(applications.getForMember(vendorId)), "Vendor loaded.");
    }

    /** Correct the application while more information is requested. Owner only. */
    @PutMapping("/{vendorId}/application")
    public ApiResponse<VendorResponse> updateApplication(@PathVariable UUID vendorId, @Valid @RequestBody ApplicationRequest body) {
        return ApiResponse.ok(VendorResponse.from(applications.updateApplication(vendorId, body.toDetails())), "Application updated.");
    }

    /** Send a corrected application back for review. Owner only. */
    @PostMapping("/{vendorId}/application/resubmit")
    public ApiResponse<VendorResponse> resubmit(@PathVariable UUID vendorId) {
        return ApiResponse.ok(VendorResponse.from(applications.resubmit(vendorId)), "Application resubmitted for review.");
    }

    /** Change the public store name, description, logo and policies. Needs MANAGE_STORE. */
    @PatchMapping("/{vendorId}/store-profile")
    public ApiResponse<VendorResponse> updateStoreProfile(@PathVariable UUID vendorId, @Valid @RequestBody StoreProfileRequest body) {
        return ApiResponse.ok(VendorResponse.from(applications.updateStoreProfile(vendorId, body.toProfile())), "Store profile updated.");
    }
}
