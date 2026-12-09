package com.multivendor.marketplace.auth.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.auth.authentication.ServiceClientAuthenticator;
import com.multivendor.marketplace.auth.web.dto.AuthDtos.ServiceTokenRequest;
import com.multivendor.marketplace.auth.web.dto.AuthDtos.ServiceTokenResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Service-to-service token endpoint. Not routed by the gateway: only reachable inside the service network. */
@RestController
@RequestMapping("/internal/v1/auth")
@RequiredArgsConstructor
public class InternalAuthController {

    private final ServiceClientAuthenticator authenticator;

    /** Client-credentials token for a service (no user). The token carries the scopes registered for that client. Callable without a token; the client secret is the credential. */
    @PostMapping("/service-token")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<ServiceTokenResponse>> serviceToken(@Valid @RequestBody ServiceTokenRequest body) {
        var token = authenticator.authenticate(body.clientId(), body.clientSecret());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(
                new ServiceTokenResponse(token.value(), "Bearer", token.expiresInSeconds()), "Service token issued."));
    }
}
