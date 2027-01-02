// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

/** Why {@link Ed25519Jws} refused a text. */
public enum JwsFailure {
    /** The text is no canonical compact JWS: wrong shape, wrong encoding or a signature of the wrong size. */
    MALFORMED,
    /** No key is known for the header, or the signature does not match. */
    SIGNATURE_INVALID,
    /** The key given for the header is no Ed25519 public key. */
    KEY_INVALID
}
