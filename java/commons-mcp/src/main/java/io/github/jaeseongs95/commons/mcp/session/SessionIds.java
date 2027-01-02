// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

/**
 * The session IDs of callers with a family, which a server recognizes again after it lost the session: an ID states for which caller it was made, in a form that
 * nobody else can make. Asked only for a caller whose {@link Caller#family()} is not {@code null}.
 */
public interface SessionIds {

    /**
     * The ID to give the caller for a new session.
     *
     * @param sessionId the ID of the session as the MCP SDK made it
     * @param caller the caller, with a family
     * @return the ID of the session from now on, of visible ASCII characters
     */
    String issue(String sessionId, Caller caller);

    /**
     * Whether {@code id} was issued by {@link #issue} to this caller, by this server or by one that reads the same IDs. An ID of any other form is not.
     *
     * @param id the ID that the client presents
     * @param caller the caller, with a family
     * @return whether it was
     */
    boolean belongsTo(String id, Caller caller);
}
