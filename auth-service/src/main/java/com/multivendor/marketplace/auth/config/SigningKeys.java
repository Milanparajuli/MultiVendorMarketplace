package com.multivendor.marketplace.auth.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

/** The RSA key pair that signs every token, loaded once from a PKCS#8 PEM file. */
public final class SigningKeys {

    private static final int MIN_KEY_BITS = 2048;

    private final RSAKey rsaKey;
    private final RSAPublicKey publicKey;

    private SigningKeys(RSAKey rsaKey, RSAPublicKey publicKey) {
        this.rsaKey = rsaKey;
        this.publicKey = publicKey;
    }

    public static SigningKeys load(Path pemFile) {
        try {
            String pem = Files.readString(pemFile, StandardCharsets.US_ASCII);
            if (!pem.contains("-----BEGIN PRIVATE KEY-----")) {
                throw new IllegalStateException("Signing key must be a PKCS#8 PEM ('BEGIN PRIVATE KEY'); see scripts/generate-dev-secrets.sh");
            }
            String base64 = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "")
                    .replaceAll("\\s", "");
            KeyFactory factory = KeyFactory.getInstance("RSA");
            if (!(factory.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64))) instanceof RSAPrivateCrtKey privateKey)) {
                throw new IllegalStateException("Signing key is not an RSA CRT private key");
            }
            if (privateKey.getModulus().bitLength() < MIN_KEY_BITS) {
                throw new IllegalStateException("Signing key must be at least " + MIN_KEY_BITS + " bits");
            }
            RSAPublicKey publicKey = (RSAPublicKey) factory.generatePublic(
                    new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            RSAKey withoutId = new RSAKey.Builder(publicKey).privateKey(privateKey).build();
            RSAKey rsaKey = new RSAKey.Builder(publicKey)
                    .privateKey(privateKey)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .keyID(withoutId.computeThumbprint().toString())
                    .build();
            return new SigningKeys(rsaKey, publicKey);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read signing key file " + pemFile, ex);
        } catch (GeneralSecurityException | JOSEException | IllegalArgumentException ex) {
            throw new IllegalStateException("Signing key file " + pemFile + " is not a valid RSA private key", ex);
        }
    }

    public RSAKey rsaKey() {
        return rsaKey;
    }

    public RSAPublicKey publicKey() {
        return publicKey;
    }

    public String keyId() {
        return rsaKey.getKeyID();
    }

    /** Public keys only, as published at {@code /.well-known/jwks.json}. */
    public JWKSet publicJwkSet() {
        return new JWKSet(rsaKey.toPublicJWK());
    }
}
