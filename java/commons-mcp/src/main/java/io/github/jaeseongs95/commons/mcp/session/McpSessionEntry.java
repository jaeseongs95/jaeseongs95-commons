// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

import io.modelcontextprotocol.spec.McpStreamableServerSession;
import org.jspecify.annotations.Nullable;

/**
 * One session that the server keeps. {@link McpSessions} guards who it belongs to and when it was used; the transport
 * guards its listening stream with {@link #streamLock}.
 */
final class McpSessionEntry {

    /**
     * One opening of a listening stream and the token family that opened it ({@code null}: a caller without a family). The
     * openings of a session are numbered, so a family check knows whether the stream it checked is still the listening one.
     */
    record ListeningOpening(long number, @Nullable String family) {
    }

    final String sessionId;
    final McpStreamableServerSession session;
    final String principalKey;
    /** The token family that the session ID was issued for, or {@code null} for an ID that is never recovered. */
    final @Nullable String family;
    /** The opening of the current listening stream, with the token family that opened it. */
    volatile @Nullable ListeningOpening listening;
    /** How many listening streams the session has opened; {@link #streamLock} guards it. */
    long openings;
    /** Orders the opening of a listening stream against notifications and the release of the stream. */
    final ReentrantLock streamLock = new ReentrantLock();
    /** The {@code list_changed} notifications that the session missed, by method, with their latest params. */
    final Map<String, @Nullable Object> missedChanges = new LinkedHashMap<>();
    Instant lastActivity;
    int inFlight;

    McpSessionEntry(String sessionId, McpStreamableServerSession session, String principalKey, @Nullable String family,
            Instant lastActivity) {
        this.sessionId = sessionId;
        this.session = session;
        this.principalKey = principalKey;
        this.family = family;
        this.lastActivity = lastActivity;
    }
}
