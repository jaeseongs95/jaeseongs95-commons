// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

/** The name a sealed value is bound to, so a value cannot be moved to another name unnoticed. */
public record SecretName(String value) {
    public SecretName {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A secret name is required");
        }
    }
}
