// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import org.jspecify.annotations.Nullable;

/**
 * The one way the value of a content column (what a person or an agent wrote: a prompt, a path, a note, a summary) goes into the database and comes out of it. The application decides
 * the form it is stored in. Because that form may differ from the value, a content column is a long text, its rules (length, shape) are checked on the value as written, and no
 * statement compares, searches or orders by it. {@code null} stays {@code null} in both directions.
 */
public interface ContentColumnCodec {
    /**
     * The form in which {@code value} is stored.
     *
     * @param value the plain content text, or {@code null}
     * @return the stored representation, or {@code null} when {@code value} is {@code null}
     */
    @Nullable String encode(@Nullable String value);

    /**
     * The value that was stored as {@code stored}.
     *
     * @param stored the stored representation, or {@code null}
     * @return the decoded content text, or {@code null} when {@code stored} is {@code null}
     */
    @Nullable String decode(@Nullable String stored);

    /**
     * Content is stored as it is written: the database is on the person's own computer or under the person's own account.
     *
     * @return a pass-through codec leaving values unchanged
     */
    static ContentColumnCodec asWritten() {
        return new ContentColumnCodec() {
            @Override
            public @Nullable String encode(@Nullable String value) {
                return value;
            }

            @Override
            public @Nullable String decode(@Nullable String stored) {
                return stored;
            }
        };
    }
}
