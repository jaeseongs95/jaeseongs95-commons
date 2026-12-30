// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

/**
 * The name a sealed value is bound to, so a value cannot be moved to another name unnoticed.
 *
 * @param value the non-blank secret name without NUL characters
 */
public record SecretName(String value) {
    /**
     * Validates that the secret name is non-blank and contains no NUL character.
     *
     * @param value the non-blank secret name without NUL characters
     * @throws IllegalArgumentException when {@code value} is {@code null}, blank, or contains a NUL character
     */
    public SecretName {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A secret name is required");
        }
        if (value.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("A secret name must not contain NUL");
        }
    }
}
