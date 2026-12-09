package com.multivendor.marketplace.auth.authentication;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.auth.AuthErrorCode;
import com.multivendor.marketplace.auth.config.AuthProperties;
import com.multivendor.marketplace.auth.token.TokenIssuer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Issues service tokens to registered services that present their secret (client-credentials). */
@Service
public class ServiceClientAuthenticator {

    private static final Logger log = LoggerFactory.getLogger(ServiceClientAuthenticator.class);

    private final AuthProperties properties;
    private final TokenIssuer tokenIssuer;

    public ServiceClientAuthenticator(AuthProperties properties, TokenIssuer tokenIssuer) {
        this.properties = properties;
        this.tokenIssuer = tokenIssuer;
    }

    public TokenIssuer.IssuedToken authenticate(String clientId, String clientSecret) {
        AuthProperties.ServiceClient client = properties.serviceClients().get(clientId);
        // Compare digests in constant time; hash the input even for unknown clients to keep timing uniform.
        byte[] presented = sha256(clientSecret);
        byte[] expected = sha256(client == null ? "\u0000unknown-client" : client.secret());
        if (!MessageDigest.isEqual(presented, expected) || client == null) {
            log.warn("Rejected service token request for client '{}'", clientId.replaceAll("[^A-Za-z0-9._-]", "?"));
            throw new BusinessException(AuthErrorCode.INVALID_CLIENT_CREDENTIALS);
        }
        return tokenIssuer.issueServiceToken(clientId, client.scopes());
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
