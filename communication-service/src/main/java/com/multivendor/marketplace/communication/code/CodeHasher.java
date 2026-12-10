package com.multivendor.marketplace.communication.code;

import com.multivendor.marketplace.communication.config.CommunicationProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Makes codes and their keyed hashes. A six-digit code hashed without a key could be found by trying all million values;
 * with HMAC and a key kept outside the database, a copy of the database alone is useless.
 */
@Component
public class CodeHasher {

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    public CodeHasher(CommunicationProperties properties) {
        this.key = new SecretKeySpec(properties.codeSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public String newCode() {
        return "%06d".formatted(random.nextInt(1_000_000));
    }

    public String hash(String tenant, CodePurpose purpose, UUID userId, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] digest = mac.doFinal((tenant + "|" + purpose + "|" + userId + "|" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    /** Constant-time comparison, so response time says nothing about how much of a guess was right. */
    public boolean matches(String expectedHash, String actualHash) {
        return MessageDigest.isEqual(expectedHash.getBytes(StandardCharsets.US_ASCII), actualHash.getBytes(StandardCharsets.US_ASCII));
    }
}
