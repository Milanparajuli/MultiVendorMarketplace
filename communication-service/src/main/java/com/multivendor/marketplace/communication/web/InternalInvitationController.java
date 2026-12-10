package com.multivendor.marketplace.communication.web;

import com.multivendor.marketplace.communication.invitation.InvitationEmails;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.time.Instant;

/** Invitation emails for vendor-service. Not routed by the gateway. Scope {@code communication.invitations}. */
@RestController
@RequestMapping("/internal/v1/invitations")
@PreAuthorize("hasAuthority('SCOPE_communication.invitations')")
public class InternalInvitationController {

    private final InvitationEmails emails;

    public InternalInvitationController(InvitationEmails emails) {
        this.emails = emails;
    }

    /** Emails an invitation to join a store's team now; 503 if it could not be sent. */
    @PostMapping("/store-team")
    public ApiResponse<Void> storeTeam(@Valid @RequestBody StoreTeamRequest body) {
        emails.storeTeam(body.email(), body.storeName(), body.token(), body.expiresAt());
        return ApiResponse.ok("Invitation sent.");
    }

    public record StoreTeamRequest(@NotBlank @Email @Size(max = 254) String email,
                                   @NotBlank @Size(max = 150) @Pattern(regexp = "^[^\\p{Cntrl}]+$") String storeName,
                                   @NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{43}$") String token,
                                   @NotNull Instant expiresAt) {
        @Override
        public String toString() {
            return "StoreTeamRequest[email=" + email + ", storeName=" + storeName + ", token=***]";
        }
    }
}
