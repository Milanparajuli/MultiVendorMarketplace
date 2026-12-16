package com.multivendor.marketplace.tenant.database;

import com.multivendor.marketplace.shared.kernel.security.PqcBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Base64;
import java.util.List;

/**
 * tenant-service's ML-KEM-1024 key pair, which seals the marketplaces' database passwords at rest. It lives in a file
 * ({@code mvm.tenant.database.key-file}), never in the database: a copy of the database alone opens no password. Made
 * on first start if the file does not exist. Losing it is recoverable: the root database login sets new passwords
 * ("Rotate password"), which are sealed with the new key.
 */
@Component
public class KemKeyStore {

    private static final Logger log = LoggerFactory.getLogger(KemKeyStore.class);
    private static final String HEADER = "mvm tenant-service ML-KEM-1024 key pair v1";

    private final PublicKey publicKey;
    private final PrivateKey privateKey;

    public KemKeyStore(@Value("${mvm.tenant.database.key-file}") Path file) {
        KeyPair keys = Files.exists(file) ? read(file) : create(file);
        this.publicKey = keys.getPublic();
        this.privateKey = keys.getPrivate();
    }

    public PublicKey publicKey() {
        return publicKey;
    }

    PrivateKey privateKey() {
        return privateKey;
    }

    private static KeyPair read(Path file) {
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
            if (lines.size() < 3 || !HEADER.equals(lines.get(0))) {
                throw new IllegalStateException("Not a tenant-service key file: " + file);
            }
            PublicKey pub = PqcBox.decodePublicKey(Base64.getDecoder().decode(lines.get(1)));
            PrivateKey priv = PqcBox.decodePrivateKey(Base64.getDecoder().decode(lines.get(2)));
            return new KeyPair(pub, priv);
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not read " + file, ex);
        }
    }

    private static KeyPair create(Path file) {
        KeyPair keys = PqcBox.generateKeyPair();
        String content = HEADER + "\n" + Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()) + "\n"
                + Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()) + "\n";
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, content, StandardCharsets.US_ASCII, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            try {
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
                // Windows: the file keeps the folder's permissions.
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not create the key file " + file, ex);
        }
        log.info("Created tenant-service's ML-KEM-1024 key pair in {}", file);
        return keys;
    }
}
