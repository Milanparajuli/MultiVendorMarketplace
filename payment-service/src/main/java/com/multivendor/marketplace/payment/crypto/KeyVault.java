package com.multivendor.marketplace.payment.crypto;

import com.multivendor.marketplace.shared.persistence.FieldEncryptor;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.payment.config.PaymentProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.UUID;

/**
 * Envelope encryption for merchant secrets. Each marketplace has its own data key, stored only wrapped by the
 * master key ({@code PAYMENT_MASTER_KEY}, outside the database). A secret is encrypted with AES-256-GCM under
 * the data key, bound to its marketplace and credential id, so a database copy alone reveals nothing and a
 * ciphertext moved to another row or marketplace does not decrypt.
 *
 * <p>Secrets must be decryptable (they sign or authorise every provider call), so they cannot be hashed.
 */
@Component
public class KeyVault {

    private final JdbcClient jdbc;
    private final FieldEncryptor master;
    private final String masterKeyId;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public KeyVault(JdbcClient jdbc, PaymentProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.master = new FieldEncryptor(properties.masterKey());
        this.masterKeyId = properties.masterKeyId();
        this.clock = clock;
    }

    public record Sealed(UUID dataKeyId, String ciphertext) {
    }

    /** Encrypts a secret for credential {@code credentialId} of the current marketplace. Call inside a transaction. */
    public Sealed seal(UUID credentialId, String secret) {
        UUID dataKeyId = activeDataKey();
        return new Sealed(dataKeyId, dataKey(dataKeyId).encrypt(secret, context(credentialId)));
    }

    public String open(UUID credentialId, UUID dataKeyId, String ciphertext) {
        return dataKey(dataKeyId).decrypt(ciphertext, context(credentialId));
    }

    private static String context(UUID credentialId) {
        return "credential:" + TenantContext.requireTenantId() + ":" + credentialId;
    }

    private UUID activeDataKey() {
        var existing = jdbc.sql("select id from data_keys where active").query(UUID.class).optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        UUID id = UuidV7.generate();
        String wrapped = master.encrypt(Base64.getEncoder().encodeToString(raw), wrapContext(id));
        try {
            jdbc.sql("insert into data_keys (id, wrapped_key, master_key_id, active, created_at) values (:id, :w, :m, true, :t)")
                    .param("id", id).param("w", wrapped).param("m", masterKeyId).param("t", java.sql.Timestamp.from(clock.instant())).update();
            return id;
        } catch (DuplicateKeyException race) {
            return jdbc.sql("select id from data_keys where active").query(UUID.class).single();
        }
    }

    private FieldEncryptor dataKey(UUID id) {
        String wrapped = jdbc.sql("select wrapped_key from data_keys where id = :id").param("id", id).query(String.class).single();
        return new FieldEncryptor(master.decrypt(wrapped, wrapContext(id)));
    }

    private static String wrapContext(UUID dataKeyId) {
        return "data-key:" + TenantContext.requireTenantId() + ":" + dataKeyId;
    }
}
