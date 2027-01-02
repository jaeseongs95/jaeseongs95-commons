// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.security.PublicKey;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * A public key of an issuer.
 *
 * @param keyId the {@code kid} of the key, or null when the issuer gave none
 * @param algorithm the {@code alg} the key is meant for, or null when the issuer gave none
 * @param publicKey the key
 */
public record VerificationKey(@Nullable String keyId, @Nullable String algorithm, PublicKey publicKey) {
    /** Checks that there is a key. */
    public VerificationKey {
        Objects.requireNonNull(publicKey, "publicKey");
    }
}
