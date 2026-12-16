package com.multivendor.marketplace.shared.kernel.security;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PqcBoxTest {

    @Test
    void onlyTheRightKeyAndContextOpenASealedSecret() {
        KeyPair mine = PqcBox.generateKeyPair();
        KeyPair other = PqcBox.generateKeyPair();
        assertThat(mine.getPublic().getAlgorithm()).startsWith("ML-KEM");

        String sealed = PqcBox.seal(mine.getPublic(), "s3cret-Pässword", "db-password:a");
        assertThat(sealed).doesNotContain("s3cret");
        assertThat(PqcBox.open(mine.getPrivate(), sealed, "db-password:a")).isEqualTo("s3cret-Pässword");
        // Sealing twice gives different values (fresh encapsulation and nonce).
        assertThat(PqcBox.seal(mine.getPublic(), "s3cret-Pässword", "db-password:a")).isNotEqualTo(sealed);

        assertThatThrownBy(() -> PqcBox.open(other.getPrivate(), sealed, "db-password:a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PqcBox.open(mine.getPrivate(), sealed, "db-password:b")).isInstanceOf(IllegalArgumentException.class);
        byte[] bytes = java.util.Base64.getDecoder().decode(sealed);
        bytes[bytes.length - 1] ^= 1;
        String tampered = java.util.Base64.getEncoder().encodeToString(bytes);
        assertThatThrownBy(() -> PqcBox.open(mine.getPrivate(), tampered, "db-password:a")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void publicAndPrivateKeysSurviveEncoding() {
        KeyPair keys = PqcBox.generateKeyPair();
        String sealed = PqcBox.seal(PqcBox.decodePublicKey(PqcBox.encodePublicKey(keys.getPublic())), "x", "c");
        assertThat(PqcBox.open(PqcBox.decodePrivateKey(keys.getPrivate().getEncoded()), sealed, "c")).isEqualTo("x");
        assertThatThrownBy(() -> PqcBox.decodePublicKey("bm90IGEga2V5")).isInstanceOf(IllegalArgumentException.class);
    }
}
