package com.multivendor.marketplace.auth.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import com.multivendor.marketplace.auth.config.SigningKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;

/**
 * Public signing keys in the standard JWK Set format (RFC 7517). This is the one response that is not wrapped
 * in the API envelope: it is a protocol document read by JWT libraries, which require this exact shape.
 */
@RestController
@RequiredArgsConstructor
public class JwksController {

    private final SigningKeys signingKeys;

    /** Public keys that verify access tokens (JSON Web Key Set). Standard format, not the envelope. */
    @GetMapping(value = "/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    @SecurityRequirements
    public ResponseEntity<Map<String, Object>> jwks() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(signingKeys.publicJwkSet().toJSONObject());
    }
}
