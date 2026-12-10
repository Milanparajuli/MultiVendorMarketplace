package com.multivendor.marketplace.vendor.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;
import java.time.Instant;

/** communication-service's internal invitation email (scope communication.invitations). */
@HttpExchange("/internal/v1/invitations")
public interface InvitationMailApi {

    /** Emails the invitation link at once; 503 if it could not be sent. */
    @PostExchange("/store-team")
    ApiResponse<Void> storeTeam(@RequestBody StoreTeamInvitation body);

    /** token: the secret for the link; sent only here, never stored or logged. */
    record StoreTeamInvitation(String email, String storeName, String token, Instant expiresAt) {
        @Override
        public String toString() {
            return "StoreTeamInvitation[email=" + email + ", storeName=" + storeName + ", token=***]";
        }
    }
}
