// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.util.Map;

/**
 * Storage encryption for values the process itself opens. The additional data binds a value
 * to its name and to the caller's data: opening it with other data fails. No call returns a key.
 */
public interface SecretSealer {
    SealedValue seal(SecretName name, byte[] plaintext, Map<String, String> aad);

    /** Throws {@code SecretSealException} when the value does not open under this name and data. */
    byte[] open(SealedValue sealed, SecretName name, Map<String, String> aad);
}
