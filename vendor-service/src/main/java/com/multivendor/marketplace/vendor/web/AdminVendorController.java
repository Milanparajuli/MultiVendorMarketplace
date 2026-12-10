package com.multivendor.marketplace.vendor.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.vendor.application.VendorReviewService;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import com.multivendor.marketplace.vendor.payout.PayoutAccountService;
import com.multivendor.marketplace.vendor.query.VendorQueryService;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.PayoutAccountResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.ReasonRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.RevealedAccountResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.ReviewRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.StatusChangeResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.VendorResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.VendorSummaryResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Marketplace staff: moderation (MODERATOR), payout verification (FINANCE), sanctions (ADMIN). */
@RestController
@RequestMapping("/api/v1/admin/vendors")
@RequiredArgsConstructor
public class AdminVendorController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "submittedAt", "businessName");

    private final VendorReviewService reviews;
    private final VendorQueryService queries;
    private final PayoutAccountService payouts;

    /** Search vendors by name or contact email, filter by status. Paged; oldest submission first by default. MODERATOR, FINANCE or ADMIN. */
    @GetMapping
    @PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
    public ApiResponse<PageResponse<VendorSummaryResponse>> search(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) VendorStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        var pageable = Pages.request(page, size, sort, SORTABLE, Sort.by(Sort.Direction.ASC, "submittedAt"));
        return ApiResponse.ok(queries.searchVendors(q, status, QueryPage.of(pageable), VendorSummaryResponse::from), "Vendors loaded.");
    }

    /** Full vendor record including application details. MODERATOR, FINANCE or ADMIN. */
    @GetMapping("/{vendorId}")
    @PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
    public ApiResponse<VendorResponse> get(@PathVariable UUID vendorId) {
        return ApiResponse.ok(VendorResponse.from(reviews.getForStaff(vendorId)), "Vendor loaded.");
    }

    /** Every status change with reason, actor and time. MODERATOR, FINANCE or ADMIN. */
    @GetMapping("/{vendorId}/status-history")
    @PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
    public ApiResponse<List<StatusChangeResponse>> statusHistory(@PathVariable UUID vendorId) {
        return ApiResponse.ok(reviews.statusHistory(vendorId).stream().map(StatusChangeResponse::from).toList(), "History loaded.");
    }

    /** Decide on an application: APPROVE (needs a verified payout account), NEEDS_INFO or REJECT (with a reason). Reviewers cannot decide on a vendor they belong to. MODERATOR or ADMIN. */
    @PostMapping("/{vendorId}/review")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<VendorResponse> review(@PathVariable UUID vendorId, @Valid @RequestBody ReviewRequest body) {
        return ApiResponse.ok(VendorResponse.from(reviews.review(vendorId, body.decision(), body.reason())), "Review recorded.");
    }

    /** Suspend an active vendor with a reason; its products disappear from the shop. ADMIN only. */
    @PostMapping("/{vendorId}/suspend")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<VendorResponse> suspend(@PathVariable UUID vendorId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(VendorResponse.from(reviews.suspend(vendorId, body.reason())), "Vendor suspended.");
    }

    /** Reactivate a suspended vendor. ADMIN only. */
    @PostMapping("/{vendorId}/reinstate")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<VendorResponse> reinstate(@PathVariable UUID vendorId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(VendorResponse.from(reviews.reinstate(vendorId, body.reason())), "Vendor reinstated.");
    }

    /** End the vendor relationship permanently. ADMIN only. */
    @PostMapping("/{vendorId}/terminate")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<VendorResponse> terminate(@PathVariable UUID vendorId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(VendorResponse.from(reviews.terminate(vendorId, body.reason())), "Vendor terminated.");
    }

    /** The vendor's payout accounts with masked numbers. FINANCE or ADMIN. */
    @GetMapping("/{vendorId}/payout-accounts")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<List<PayoutAccountResponse>> payoutAccounts(@PathVariable UUID vendorId) {
        return ApiResponse.ok(payouts.listForStaff(vendorId).stream().map(PayoutAccountResponse::from).toList(), "Payout accounts loaded.");
    }

    /** POST, not GET: revealing is an audited action and must never be cached or prefetched. */
    @PostMapping("/{vendorId}/payout-accounts/{accountId}/reveal")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ResponseEntity<ApiResponse<RevealedAccountResponse>> reveal(@PathVariable UUID vendorId, @PathVariable UUID accountId) {
        String number = payouts.reveal(vendorId, accountId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(new RevealedAccountResponse(accountId, number), "Account number revealed; this access was recorded."));
    }

    /** Verify a pending payout account; it replaces the previously verified one. Not allowed on a vendor you belong to. FINANCE or ADMIN. */
    @PostMapping("/{vendorId}/payout-accounts/{accountId}/verify")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<PayoutAccountResponse> verify(@PathVariable UUID vendorId, @PathVariable UUID accountId) {
        return ApiResponse.ok(PayoutAccountResponse.from(payouts.verify(vendorId, accountId)), "Payout account verified.");
    }

    /** Reject a pending payout account with a reason. FINANCE or ADMIN. */
    @PostMapping("/{vendorId}/payout-accounts/{accountId}/reject")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<PayoutAccountResponse> reject(@PathVariable UUID vendorId, @PathVariable UUID accountId,
                                                     @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(PayoutAccountResponse.from(payouts.reject(vendorId, accountId, body.reason())), "Payout account rejected.");
    }
}
