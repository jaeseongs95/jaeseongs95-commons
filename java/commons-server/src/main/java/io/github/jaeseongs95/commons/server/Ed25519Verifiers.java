// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Objects;

import lombok.extern.slf4j.Slf4j;

/** Ed25519 signature verification using JDK providers only. A key or a signature that cannot be read proves nothing. */
@Slf4j
public final class Ed25519Verifiers {
    private static final String ALGORITHM = "Ed25519";

    private Ed25519Verifiers() {
    }

    /**
     * Verifies an Ed25519 signature over {@code message} using the X.509-encoded public key.
     *
     * @param publicKey the Base64 of the X.509 encoding of the Ed25519 public key
     * @param message   the signed message bytes
     * @param signature the Base64 of the Ed25519 signature over {@code message}
     * @return {@code true} if {@code publicKey} and {@code signature} decode cleanly and verify {@code message}; {@code false} otherwise
     * @throws NullPointerException when {@code publicKey}, {@code message}, or {@code signature} is null
     * @throws IllegalStateException when the Java runtime does not provide Ed25519
     */
    public static boolean verifies(String publicKey, byte[] message, String signature) {
        Objects.requireNonNull(publicKey, "publicKey");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(signature, "signature");
        try {
            PublicKey key = KeyFactory.getInstance(ALGORITHM).generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)));
            Signature verifier = Signature.getInstance(ALGORITHM);
            verifier.initVerify(key);
            verifier.update(message);
            return verifier.verify(Base64.getDecoder().decode(signature));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("The Java runtime has no " + ALGORITHM + ".", missing);
        } catch (InvalidKeySpecException | InvalidKeyException | SignatureException | IllegalArgumentException unreadable) {
            LOG.debug("A key or a signature that cannot be read proves nothing", unreadable);
            return false;
        }
    }
}
