package com.multivendor.marketplace.vendor.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.vendor.member.MemberService;
import com.multivendor.marketplace.vendor.payout.PayoutAccountService;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.AddMemberRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.MemberResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.PayoutAccountRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.PayoutAccountResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.PermissionsRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** The owner's team and payout accounts. */
@RestController
@RequestMapping("/api/v1/vendors/{vendorId}")
@RequiredArgsConstructor
public class VendorTeamController {

    private final MemberService members;
    private final PayoutAccountService payouts;

    /** The vendor's team with roles and permissions. Any member. */
    @GetMapping("/members")
    public ApiResponse<List<MemberResponse>> members(@PathVariable UUID vendorId) {
        return ApiResponse.ok(members.list(vendorId).stream().map(MemberResponse::from).toList(), "Team loaded.");
    }

    /** Add a registered user as staff with chosen permissions (not owner-only ones). Needs MANAGE_STAFF. */
    @com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature(com.multivendor.marketplace.shared.kernel.tenant.Feature.VENDOR_STAFF)
    @PostMapping("/members")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<MemberResponse>> addMember(@PathVariable UUID vendorId, @Valid @RequestBody AddMemberRequest body) {
        var member = members.addStaff(vendorId, body.email().strip().toLowerCase(), body.permissions());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(MemberResponse.from(member), "Team member added."));
    }

    /** Change a staff member's permissions. Needs MANAGE_STAFF. */
    @PutMapping("/members/{memberId}/permissions")
    public ApiResponse<MemberResponse> changePermissions(@PathVariable UUID vendorId, @PathVariable UUID memberId,
                                                         @Valid @RequestBody PermissionsRequest body) {
        return ApiResponse.ok(MemberResponse.from(members.changePermissions(vendorId, memberId, body.permissions())), "Permissions updated.");
    }

    /** Remove a staff member; their vendor access ends immediately. Needs MANAGE_STAFF. */
    @DeleteMapping("/members/{memberId}")
    public ApiResponse<Void> removeMember(@PathVariable UUID vendorId, @PathVariable UUID memberId) {
        members.remove(vendorId, memberId);
        return ApiResponse.ok("Team member removed.");
    }

    /** The vendor's payout accounts with masked numbers. Needs MANAGE_PAYOUTS. */
    @GetMapping("/payout-accounts")
    public ApiResponse<List<PayoutAccountResponse>> payoutAccounts(@PathVariable UUID vendorId) {
        return ApiResponse.ok(payouts.listForMember(vendorId).stream().map(PayoutAccountResponse::from).toList(), "Payout accounts loaded.");
    }

    /** Submit a bank or wallet account for verification by finance; the number is stored encrypted. Needs MANAGE_PAYOUTS. */
    @PostMapping("/payout-accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<PayoutAccountResponse>> submitPayoutAccount(@PathVariable UUID vendorId,
                                                                                 @Valid @RequestBody PayoutAccountRequest body) {
        var account = payouts.submit(vendorId, body.method(), body.accountName(), body.accountNumber(), body.bankName(), body.bankBranch());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(PayoutAccountResponse.from(account), "Payout account submitted for verification."));
    }
}
