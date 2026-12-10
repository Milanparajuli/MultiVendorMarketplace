package com.multivendor.marketplace.vendor.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.vendor.invitation.InvitationService;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.InvitationPreviewResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.InvitationTokenRequest;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.MemberResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The invited person's side of a store team invitation. The link's token goes in the body, never in a URL. */
@RestController
@RequestMapping("/api/v1/vendor-invitations")
@RequiredArgsConstructor
public class InvitationController {

    private final InvitationService invitations;

    /** Which store invites you, the (masked) email it was sent to and what you could do there. No sign-in needed. */
    @PostMapping("/preview")
    public ApiResponse<InvitationPreviewResponse> preview(@Valid @RequestBody InvitationTokenRequest body) {
        return ApiResponse.ok(InvitationPreviewResponse.from(invitations.preview(body.token())), "Invitation loaded.");
    }

    /**
     * Join the store's team. Signed in with the invited email (INVITATION_EMAIL_MISMATCH otherwise). Accepting again
     * returns the same membership. Then refresh the session token to get the VENDOR_STAFF role.
     */
    @PostMapping("/accept")
    public ApiResponse<MemberResponse> accept(@Valid @RequestBody InvitationTokenRequest body) {
        return ApiResponse.ok(MemberResponse.from(invitations.accept(body.token())), "Welcome to the team.");
    }
}
