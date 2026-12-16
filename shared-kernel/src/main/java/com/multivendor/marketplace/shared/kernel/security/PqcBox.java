package com.multivendor.marketplace.shared.kernel.security;

import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.KEM;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * Post-quantum public-key encryption of small secrets (database passwords), with no RSA: ML-KEM-1024 (NIST FIPS 203)
 * agrees a key with the holder of the public key, HKDF-SHA-256 turns it into an AES-256 key, and AES-256-GCM encrypts
 * and authenticates the secret. Everything is in the JDK (Java 24+).
 *
 * <p>Sealed form (base64): {@code version(1) | ML-KEM encapsulation | nonce(12) | ciphertext+tag}. The {@code context}
 * (e.g. {@code "db-password:<tenant id>"}) is bound into the key and the tag, so a sealed value cannot be moved to
 * another record and still open.
 */
public final class PqcBox {

    public static final String KEM_ALGORITHM = "ML-KEM-1024";
    private static final byte VERSION = 1;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final byte[] SALT = "mvm-pqc-box-v1".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RANDOM = new SecureRandom();

    private PqcBox() {
    }

    public static KeyPair generateKeyPair() {
        try {
            return KeyPairGenerator.getInstance(KEM_ALGORITHM).generateKeyPair();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("ML-KEM-1024 is not available in this Java runtime", ex);
        }
    }

    public static String encodePublicKey(PublicKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    public static PublicKey decodePublicKey(String base64) {
        try {
            return KeyFactory.getInstance("ML-KEM").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalArgumentException("Not an ML-KEM public key", ex);
        }
    }

    public static PrivateKey decodePrivateKey(byte[] pkcs8) {
        try {
            return KeyFactory.getInstance("ML-KEM").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalArgumentException("Not an ML-KEM private key", ex);
        }
    }

    public static PublicKey decodePublicKey(byte[] x509) {
        return decodePublicKey(Base64.getEncoder().encodeToString(x509));
    }

    /** Encrypts {@code secret} so only the holder of {@code recipient}'s private key can read it. */
    public static String seal(PublicKey recipient, String secret, String context) {
        try {
            KEM.Encapsulated agreed = KEM.getInstance("ML-KEM").newEncapsulator(recipient).encapsulate();
            byte[] encapsulation = agreed.encapsulation();
            byte[] nonce = new byte[NONCE_BYTES];
            RANDOM.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, aesKey(agreed.key(), context), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] sealed = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[1 + encapsulation.length + NONCE_BYTES + sealed.length];
            out[0] = VERSION;
            System.arraycopy(encapsulation, 0, out, 1, encapsulation.length);
            System.arraycopy(nonce, 0, out, 1 + encapsulation.length, NONCE_BYTES);
            System.arraycopy(sealed, 0, out, 1 + encapsulation.length + NONCE_BYTES, sealed.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Could not seal the secret", ex);
        }
    }

    /** Opens a value made by {@link #seal}; fails if it was changed, or sealed for another key or context. */
    public static String open(PrivateKey key, String sealedBase64, String context) {
        try {
            byte[] all = Base64.getDecoder().decode(sealedBase64);
            KEM.Decapsulator decapsulator = KEM.getInstance("ML-KEM").newDecapsulator(key);
            int encapsulationLength = decapsulator.encapsulationSize();
            if (all.length < 1 + encapsulationLength + NONCE_BYTES + TAG_BITS / 8 || all[0] != VERSION) {
                throw new IllegalArgumentException("Not a sealed value");
            }
            byte[] encapsulation = Arrays.copyOfRange(all, 1, 1 + encapsulationLength);
            int nonceAt = 1 + encapsulationLength;
            SecretKey agreed = decapsulator.decapsulate(encapsulation);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, aesKey(agreed, context), new GCMParameterSpec(TAG_BITS, all, nonceAt, NONCE_BYTES));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] plain = cipher.doFinal(all, nonceAt + NONCE_BYTES, all.length - nonceAt - NONCE_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalArgumentException("The sealed value could not be opened", ex);
        }
    }

    private static SecretKey aesKey(SecretKey agreed, String context) throws GeneralSecurityException {
        KDF hkdf = KDF.getInstance("HKDF-SHA256");
        return hkdf.deriveKey("AES", HKDFParameterSpec.ofExtract().addIKM(agreed).addSalt(SALT)
                .thenExpand(context.getBytes(StandardCharsets.UTF_8), 32));
    }
}
