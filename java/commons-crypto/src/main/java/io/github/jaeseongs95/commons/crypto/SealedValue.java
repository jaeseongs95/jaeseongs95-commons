// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import org.jspecify.annotations.Nullable;

/**
 * The stored form of a sealed value, text only so it fits a text column. The format is the sealer's own.
 *
 * @param text the non-empty encoded sealed token
 */
public record SealedValue(String text) {
    /**
     * Validates that the sealed value text is non-empty.
     *
     * @param text the non-empty encoded sealed token
     * @throws IllegalArgumentException when {@code text} is {@code null} or empty
     */
    public SealedValue {
        if (lacksText(text)) {
            throw new IllegalArgumentException("A sealed value is not empty");
        }
    }

    /** A caller without null checks can still pass null, which the contract refuses like an empty text. */
    private static boolean lacksText(@Nullable String text) {
        return text == null || text.isEmpty();
    }
}
