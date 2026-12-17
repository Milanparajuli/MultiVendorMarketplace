package com.multivendor.marketplace.auth;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** One Postgres container and one throw-away signing key for all auth tests. */
@TestConfiguration(proxyBeanMethods = false)
@org.springframework.context.annotation.Import(com.multivendor.marketplace.shared.test.TenantTestConfiguration.class)
public class AuthTestSupport {

    public static final String VENDOR_CLIENT_SECRET = "test-vendor-service-secret-0123456789abcdef";
    /** The test marketplace's administrator (created like a new marketplace's first admin). */
    public static final String ADMIN_EMAIL = "admin@himalbazaar.test";
    public static final String ADMIN_PASSWORD = "Admin-Passw0rd!";
    /** The platform super-admin (the bootstrap account). */
    public static final String SUPER_ADMIN_EMAIL = "owner@platform.test";
    public static final String SUPER_ADMIN_PASSWORD = "Platform-Passw0rd!";

    @Bean
    org.springframework.boot.ApplicationRunner testMarketplaceAdmin(com.multivendor.marketplace.auth.user.FirstAdminInitializer firstAdmin,
                                                                    org.springframework.transaction.PlatformTransactionManager tm,
                                                                    tools.jackson.databind.json.JsonMapper json) {
        return args -> com.multivendor.marketplace.shared.kernel.tenant.TenantContext.run(com.multivendor.marketplace.shared.test.TestTenant.KEY,
                () -> new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(status ->
                        firstAdmin.initialize(com.multivendor.marketplace.shared.test.TestTenant.ID, json.valueToTree(java.util.Map.of("admin",
                                java.util.Map.of("email", ADMIN_EMAIL, "fullName", "Test Admin", "phone", "+9779800000001",
                                        "passwordHash", org.springframework.security.crypto.factory.PasswordEncoderFactories
                                                .createDelegatingPasswordEncoder().encode(ADMIN_PASSWORD)))))));
    }

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:18-alpine");
    }

    @Bean
    DynamicPropertyRegistrar authProperties() {
        Path key = writeSigningKey();
        return registry -> {
            registry.add("mvm.auth.signing-key-path", key::toString);
            registry.add("mvm.auth.service-clients.vendor-service.secret", () -> VENDOR_CLIENT_SECRET);
            registry.add("mvm.auth.bootstrap-admin.email", () -> SUPER_ADMIN_EMAIL);
            registry.add("mvm.auth.bootstrap-admin.password", () -> SUPER_ADMIN_PASSWORD);
        };
    }

    static Path writeSigningKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            String body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
            Path file = Files.createTempFile("mvm-test-signing", ".pem");
            Files.writeString(file, "-----BEGIN PRIVATE KEY-----\n" + body + "\n-----END PRIVATE KEY-----\n");
            file.toFile().deleteOnExit();
            return file;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
