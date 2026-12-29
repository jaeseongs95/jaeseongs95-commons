// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

/** The stored form of a sealed value, text only so it fits a text column. The format is the sealer's own. */
public record SealedValue(String text) {
    public SealedValue {
        if (text == null || text.isEmpty()) {
            throw new IllegalArgumentException("A sealed value is not empty");
        }
    }
}
