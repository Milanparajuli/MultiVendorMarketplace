package com.multivendor.marketplace.communication.mail;

import com.multivendor.marketplace.shared.kernel.security.PqcBox;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.util.Base64;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * This service's ML-KEM-1024 key pair, which seals the marketplaces' SMTP passwords. It lives in a file, never in the
 * database, so a copy of a database opens no password. Made on first start. If it is lost, administrators enter their
 * SMTP passwords again.
 */
@Component
class MailKey {

    private static final String HEADER = "mvm communication-service ML-KEM-1024 key pair v1";

    private final KeyPair keys;

    MailKey(@Value("${mvm.communication.mail.key-file}") Path file) {
        this.keys = Files.exists(file) ? read(file) : create(file);
    }

    String seal(String password, String context) {
        return PqcBox.seal(keys.getPublic(), password, context);
    }

    String open(String sealed, String context) {
        return PqcBox.open(keys.getPrivate(), sealed, context);
    }

    private static KeyPair read(Path file) {
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
            if (lines.size() < 3 || !HEADER.equals(lines.get(0))) {
                throw new IllegalStateException("Not a mail key file: " + file);
            }
            return new KeyPair(PqcBox.decodePublicKey(Base64.getDecoder().decode(lines.get(1))),
                    PqcBox.decodePrivateKey(Base64.getDecoder().decode(lines.get(2))));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        }
    }

    private static KeyPair create(Path file) {
        KeyPair pair = PqcBox.generateKeyPair();
        Base64.Encoder base64 = Base64.getEncoder();
        String content = HEADER + "\n" + base64.encodeToString(pair.getPublic().getEncoded()) + "\n"
                + base64.encodeToString(pair.getPrivate().getEncoded()) + "\n";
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
        } catch (IOException e) {
            throw new UncheckedIOException("Could not create the key file " + file, e);
        }
        return pair;
    }
}
