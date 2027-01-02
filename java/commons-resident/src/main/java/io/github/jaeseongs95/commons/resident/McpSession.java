// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import org.jspecify.annotations.Nullable;

/**
 * The MCP session of an agent with the server, as each request names it.
 *
 * @param id the session that the server has given, or {@code null} before it has given one
 * @param protocol the version of MCP that the two have agreed on, or {@code null} before that
 */
public record McpSession(@Nullable String id, @Nullable String protocol) {

    /** Before the first answer of the server. */
    public static final McpSession NONE = new McpSession(null, null);
}
