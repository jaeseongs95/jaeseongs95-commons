// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Who sent a request, as the application tells it.
 *
 * @param principalKey what the sessions of this caller are bound to: no other key reaches them
 * @param authorId whom the calls of the request are made for, carried to the tools under {@link StreamableHttpTransport#AUTHOR_KEY}; {@code null} for none
 * @param family the grant that the caller's token belongs to, or {@code null} for a caller whose sessions are never recovered and whose streams are never ended
 */
public record Caller(String principalKey, @Nullable String authorId, @Nullable String family) {

    /**
     * Refuses a caller without a key.
     *
     * @throws NullPointerException when {@code principalKey} is {@code null}
     */
    public Caller {
        Objects.requireNonNull(principalKey, "principalKey");
    }
}
