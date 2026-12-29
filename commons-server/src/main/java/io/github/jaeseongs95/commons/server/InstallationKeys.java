// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** The Ed25519 keys of installations (JDK providers only). A key or a signature that cannot be read proves nothing. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
@Slf4j
public final class InstallationKeys {
    private static final String ALGORITHM = "Ed25519";

    /** @param publicKey the Base64 of the X.509 encoding; @param signature the Base64 of the signature of the message */
    public static boolean verifies(String publicKey, byte[] message, String signature) {
        try {
            PublicKey key = KeyFactory.getInstance(ALGORITHM).generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)));
            Signature verifier = Signature.getInstance(ALGORITHM);
            verifier.initVerify(key);
            verifier.update(message);
            return verifier.verify(Base64.getDecoder().decode(signature));
        } catch (GeneralSecurityException | IllegalArgumentException unreadable) {
            LOG.debug("A key or a signature that cannot be read proves nothing", unreadable);
            return false;
        }
    }
}
