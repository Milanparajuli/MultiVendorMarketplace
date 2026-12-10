package com.multivendor.marketplace.payment.provider;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.payment.PaymentErrorCode;
import com.multivendor.marketplace.payment.config.PaymentProperties;
import com.multivendor.marketplace.payment.crypto.KeyVault;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The marketplace's merchant credentials per provider. Saving new ones adds a version and retires the old one,
 * which stays readable so that payments started with it can still be verified. Secrets are write-only.
 */
@Component
public class CredentialStore {

    private final JdbcClient jdbc;
    private final KeyVault vault;
    private final AuditTrail audit;
    private final PaymentProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;

    public CredentialStore(JdbcClient jdbc, KeyVault vault, AuditTrail audit, PaymentProperties properties, Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.vault = vault;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** What staff see: never the secret, only its last characters. */
    public record Summary(UUID id, PaymentProvider provider, ProviderEnvironment environment, String merchantCode, String secretHint,
                          int version, boolean active, Instant createdAt, Instant retiredAt) {
    }

    private record Row(UUID id, String provider, String environment, String merchantCode, String secretCiphertext, String secretHint,
                       UUID dataKeyId, int credentialVersion, boolean active, Instant createdAt, Instant retiredAt) {
    }

    public Summary save(PaymentProvider provider, ProviderEnvironment environment, String merchantCode, String secret, UUID actor) {
        if (environment == ProviderEnvironment.TEST && !properties.allowTestCredentials()) {
            throw new BusinessException(PaymentErrorCode.TEST_CREDENTIALS_NOT_ALLOWED);
        }
        return tx.execute(status -> {
            Instant now = clock.instant();
            // Serialises concurrent saves for one provider: versions stay consecutive and one stays active.
            jdbc.sql("select pg_advisory_xact_lock(hashtext('credentials:' || :p))").param("p", provider.name()).query().singleRow();
            int version = jdbc.sql("select coalesce(max(credential_version), 0) + 1 from provider_credentials where provider = :p")
                    .param("p", provider.name()).query(Integer.class).single();
            jdbc.sql("update provider_credentials set active = false, retired_at = :t where provider = :p and active")
                    .param("t", Timestamp.from(now)).param("p", provider.name()).update();
            UUID id = UuidV7.generate();
            KeyVault.Sealed sealed = vault.seal(id, secret);
            String hint = secret.length() <= 4 ? "****" : secret.substring(secret.length() - 4);
            jdbc.sql("""
                    insert into provider_credentials (id, provider, environment, merchant_code, secret_ciphertext, secret_hint, data_key_id,
                                                      credential_version, active, created_by, created_at)
                    values (:id, :p, :e, :m, :c, :h, :k, :v, true, :by, :t)""")
                    .param("id", id).param("p", provider.name()).param("e", environment.name()).param("m", merchantCode)
                    .param("c", sealed.ciphertext()).param("h", hint).param("k", sealed.dataKeyId()).param("v", version)
                    .param("by", actor).param("t", Timestamp.from(now)).update();
            audit.record("PAYMENT_CREDENTIALS_SAVED", "PAYMENT_PROVIDER", provider.name(),
                    Map.of("environment", environment.name(), "version", version, "secretHint", "****" + hint));
            return summary(find(id).orElseThrow());
        });
    }

    /** Turns the provider off for new payments; payments already started are still verified. */
    public void disable(PaymentProvider provider) {
        tx.executeWithoutResult(status -> {
            int changed = jdbc.sql("update provider_credentials set active = false, retired_at = :t where provider = :p and active")
                    .param("t", Timestamp.from(clock.instant())).param("p", provider.name()).update();
            if (changed == 0) {
                throw new BusinessException(PaymentErrorCode.PROVIDER_NOT_CONFIGURED);
            }
            audit.record("PAYMENT_CREDENTIALS_DISABLED", "PAYMENT_PROVIDER", provider.name(), Map.of());
        });
    }

    public List<Summary> list() {
        return jdbc.sql("select * from provider_credentials order by provider, credential_version desc")
                .query(Row.class).list().stream().map(CredentialStore::summary).toList();
    }

    public Optional<Summary> activeSummary(PaymentProvider provider) {
        return jdbc.sql("select * from provider_credentials where provider = :p and active").param("p", provider.name())
                .query(Row.class).optional().map(CredentialStore::summary);
    }

    /** The credentials new payments use, decrypted. */
    public Optional<Credentials> active(PaymentProvider provider) {
        return jdbc.sql("select * from provider_credentials where provider = :p and active").param("p", provider.name())
                .query(Row.class).optional().map(this::open);
    }

    /** The credentials a payment was started with (possibly retired since), decrypted. */
    public Credentials byId(UUID id) {
        return find(id).map(this::open).orElseThrow(() -> new IllegalStateException("credential " + id + " missing"));
    }

    private Optional<Row> find(UUID id) {
        return jdbc.sql("select * from provider_credentials where id = :id").param("id", id).query(Row.class).optional();
    }

    private Credentials open(Row r) {
        return new Credentials(r.id(), PaymentProvider.valueOf(r.provider()), ProviderEnvironment.valueOf(r.environment()), r.merchantCode(),
                vault.open(r.id(), r.dataKeyId(), r.secretCiphertext()));
    }

    private static Summary summary(Row r) {
        return new Summary(r.id(), PaymentProvider.valueOf(r.provider()), ProviderEnvironment.valueOf(r.environment()), r.merchantCode(),
                "****" + r.secretHint(), r.credentialVersion(), r.active(), r.createdAt(), r.retiredAt());
    }
}
