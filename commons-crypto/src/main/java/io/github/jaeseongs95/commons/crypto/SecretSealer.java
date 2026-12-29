// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.util.Map;

/**
 * Storage encryption for values the process itself opens. The additional data binds a value
 * to its name and to the caller's data: opening it with other data fails. No call returns a key.
 */
public interface SecretSealer {
    /**
     * Seals {@code plaintext} bound to {@code name} and additional authenticated data {@code aad}.
     *
     * @param name the logical secret name to authenticate
     * @param plaintext the plaintext bytes to encrypt
     * @param aad caller-supplied key/value pairs authenticated alongside the secret
     * @return the sealed representation suitable for storage
     * @throws SecretSealException when the sealing key is unavailable or encryption fails
     */
    SealedValue seal(SecretName name, byte[] plaintext, Map<String, String> aad);

    /**
     * Opens {@code sealed} and verifies its authentication tag under {@code name} and {@code aad}.
     *
     * @param sealed the previously sealed token
     * @param name the logical secret name expected in the authenticated data
     * @param aad the caller-supplied key/value pairs expected in the authenticated data
     * @return the decrypted plaintext bytes
     * @throws SecretSealException when the value does not open under this key, name and data, or the key is unavailable
     */
    byte[] open(SealedValue sealed, SecretName name, Map<String, String> aad);
}
