package com.multivendor.marketplace.vendor.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.vendor.member.MemberService;
import com.multivendor.marketplace.vendor.member.RoleService;
import com.multivendor.marketplace.vendor.invitation.InvitationService;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.InvitationRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.InvitationResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.RoleRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.RoleResponse;
import java.time.Clock;
import java.time.Instant;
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

/**
 * A store's team (members, roles, invitations) and payout accounts. Team changes need MANAGE_STAFF and only hand out
 * permissions the caller holds; the owner holds them all.
 */
@RestController
@RequestMapping("/api/v1/vendors/{vendorId}")
@RequiredArgsConstructor
public class VendorTeamController {

    private final MemberService members;
    private final RoleService roles;
    private final InvitationService invitations;
    private final PayoutAccountService payouts;
    private final Clock clock;

    /** The vendor's team with roles and permissions. Needs MANAGE_STAFF. */
    @GetMapping("/members")
    public ApiResponse<List<MemberResponse>> members(@PathVariable UUID vendorId) {
        return ApiResponse.ok(members.list(vendorId).stream().map(MemberResponse::from).toList(), "Team loaded.");
    }

    /**
     * Add a registered user as staff at once, with store roles and direct permissions (not owner-only ones). Someone
     * without an account: send an invitation. Needs MANAGE_STAFF, and only what you hold yourself.
     */
    @com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature(com.multivendor.marketplace.shared.kernel.tenant.Feature.VENDOR_STAFF)
    @PostMapping("/members")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<MemberResponse>> addMember(@PathVariable UUID vendorId, @Valid @RequestBody AddMemberRequest body) {
        var member = members.addStaff(vendorId, body.email().strip().toLowerCase(), body.roles(), body.permissions());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(MemberResponse.from(member), "Team member added."));
    }

    /**
     * Replace a staff member's roles and direct permissions; takes effect on their next request. Needs MANAGE_STAFF; you
     * cannot change yourself, the owner, or someone holding permissions you do not.
     */
    @PutMapping("/members/{memberId}/permissions")
    public ApiResponse<MemberResponse> changePermissions(@PathVariable UUID vendorId, @PathVariable UUID memberId,
                                                         @Valid @RequestBody PermissionsRequest body) {
        return ApiResponse.ok(MemberResponse.from(members.changeAccess(vendorId, memberId, body.roles(), body.permissions())), "Access updated.");
    }

    /** Remove a staff member; their vendor access ends immediately. Needs MANAGE_STAFF; same limits as changing access. */
    @DeleteMapping("/members/{memberId}")
    public ApiResponse<Void> removeMember(@PathVariable UUID vendorId, @PathVariable UUID memberId) {
        members.remove(vendorId, memberId);
        return ApiResponse.ok("Team member removed.");
    }

    /** The store's roles, by name, with how many members and open invitations hold each. Needs MANAGE_STAFF. */
    @GetMapping("/roles")
    public ApiResponse<List<RoleResponse>> roles(@PathVariable UUID vendorId) {
        return ApiResponse.ok(roles.list(vendorId).stream().map(RoleResponse::from).toList(), "Roles loaded.");
    }

    /** Create a role (a named set of permissions, up to 30 per store). Needs MANAGE_STAFF and the permissions it gives. */
    @PostMapping("/roles")
    public ResponseEntity<ApiResponse<RoleResponse>> createRole(@PathVariable UUID vendorId, @Valid @RequestBody RoleRequest body) {
        var role = roles.create(vendorId, body.cleanName(), body.cleanDescription(), body.permissions());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(RoleResponse.from(role), "Role created."));
    }

    /** Rename a role or change its permissions; everyone holding it gets the change. Needs MANAGE_STAFF and both the old and new permissions. */
    @PutMapping("/roles/{roleId}")
    public ApiResponse<RoleResponse> updateRole(@PathVariable UUID vendorId, @PathVariable UUID roleId, @Valid @RequestBody RoleRequest body) {
        return ApiResponse.ok(RoleResponse.from(roles.update(vendorId, roleId, body.cleanName(), body.cleanDescription(), body.permissions())),
                "Role updated.");
    }

    /** Delete a role nobody holds (ROLE_IN_USE otherwise). Needs MANAGE_STAFF. */
    @DeleteMapping("/roles/{roleId}")
    public ApiResponse<Void> deleteRole(@PathVariable UUID vendorId, @PathVariable UUID roleId) {
        roles.delete(vendorId, roleId);
        return ApiResponse.ok("Role deleted.");
    }

    /** Open invitations, newest first; ones past their date show as EXPIRED. Needs MANAGE_STAFF. */
    @GetMapping("/invitations")
    public ApiResponse<List<InvitationResponse>> invitations(@PathVariable UUID vendorId) {
        Instant now = clock.instant();
        return ApiResponse.ok(invitations.open(vendorId).stream().map(i -> InvitationResponse.from(i, now)).toList(), "Invitations loaded.");
    }

    /**
     * Invite someone by email, with or without an account, to join with roles and permissions. They get a link valid
     * for 7 days and join once they sign in with that email and accept. Up to 20 open invitations. Needs MANAGE_STAFF.
     */
    @com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature(com.multivendor.marketplace.shared.kernel.tenant.Feature.VENDOR_STAFF)
    @PostMapping("/invitations")
    public ResponseEntity<ApiResponse<InvitationResponse>> invite(@PathVariable UUID vendorId, @Valid @RequestBody InvitationRequest body) {
        var invitation = invitations.invite(vendorId, body.email().strip().toLowerCase(), body.roles(), body.permissions());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(InvitationResponse.from(invitation, clock.instant()), "Invitation sent."));
    }

    /** Email the invitation again with a new link and 7 more days; the old link stops working. Needs MANAGE_STAFF. */
    @PostMapping("/invitations/{invitationId}/resend")
    public ApiResponse<InvitationResponse> resend(@PathVariable UUID vendorId, @PathVariable UUID invitationId) {
        return ApiResponse.ok(InvitationResponse.from(invitations.resend(vendorId, invitationId), clock.instant()), "Invitation sent again.");
    }

    /** Withdraw an invitation; its link stops working. Needs MANAGE_STAFF. */
    @DeleteMapping("/invitations/{invitationId}")
    public ApiResponse<Void> revoke(@PathVariable UUID vendorId, @PathVariable UUID invitationId) {
        invitations.revoke(vendorId, invitationId);
        return ApiResponse.ok("Invitation withdrawn.");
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
