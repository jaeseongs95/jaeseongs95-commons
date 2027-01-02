// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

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
        if (lacksText(value)) {
            throw new IllegalArgumentException("A secret name is required");
        }
        if (value.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("A secret name must not contain NUL");
        }
    }

    /**
     * Returns the name {@code value} where the caller's names have a form of their own, such as a name that is also used as a file name.
     *
     * @param value the name
     * @param form the form the whole name must have
     * @return the name
     * @throws IllegalArgumentException when {@code value} is no name or does not match {@code form}
     */
    public static SecretName of(String value, Pattern form) {
        SecretName name = new SecretName(value);
        if (!form.matcher(value).matches()) {
            throw new IllegalArgumentException("A secret name does not have the required form");
        }
        return name;
    }

    /** A caller without null checks can still pass null, which the contract refuses like an empty text. */
    private static boolean lacksText(@Nullable String text) {
        return text == null || text.isBlank();
    }
}
