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
public class AuthTestSupport {

    public static final String VENDOR_CLIENT_SECRET = "test-vendor-service-secret-0123456789abcdef";
    public static final String ADMIN_EMAIL = "admin@himalbazaar.test";
    public static final String ADMIN_PASSWORD = "Admin-Passw0rd!";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:17-alpine");
    }

    @Bean
    DynamicPropertyRegistrar authProperties() {
        Path key = writeSigningKey();
        return registry -> {
            registry.add("mvm.auth.signing-key-path", key::toString);
            registry.add("mvm.auth.service-clients.vendor-service.secret", () -> VENDOR_CLIENT_SECRET);
            registry.add("mvm.auth.bootstrap-admin.email", () -> ADMIN_EMAIL);
            registry.add("mvm.auth.bootstrap-admin.password", () -> ADMIN_PASSWORD);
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
