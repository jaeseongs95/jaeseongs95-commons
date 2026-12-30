// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;

/** A codec that stores content backwards: a test sees whether a column was written through the codec and read back through it. */
public final class ReversedContent implements ContentColumnCodec {
    /** Creates a reversing test codec. */
    public ReversedContent() {
    }
    @Override
    public @Nullable String encode(@Nullable String value) {
        return value == null ? null : new StringBuilder(value).reverse().toString();
    }

    @Override
    public @Nullable String decode(@Nullable String stored) {
        return encode(stored);
    }
}
