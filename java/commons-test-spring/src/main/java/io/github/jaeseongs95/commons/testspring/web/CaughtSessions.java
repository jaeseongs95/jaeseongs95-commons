// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionIdListener;
import jakarta.servlet.http.HttpSessionListener;

/**
 * Keeps the live sessions of the servlet container, so that a test can read one or shorten its life. As a bean of a Spring Boot application with an embedded server ({@code @Import}) it is
 * registered as a listener by itself.
 */
public final class CaughtSessions implements HttpSessionListener, HttpSessionIdListener {

    private final Map<String, HttpSession> sessions = new ConcurrentHashMap<>();

    /** No session yet. */
    public CaughtSessions() {
    }

    @Override
    public void sessionCreated(HttpSessionEvent event) {
        sessions.put(event.getSession().getId(), event.getSession());
    }

    @Override
    public void sessionIdChanged(HttpSessionEvent event, String oldSessionId) {
        sessions.remove(oldSessionId);
        sessions.put(event.getSession().getId(), event.getSession());
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent event) {
        sessions.remove(event.getSession().getId());
    }

    /**
     * The live session of an id.
     *
     * @param id the id of the session now
     * @return the session
     * @throws NullPointerException if the container has no live session of this id
     */
    public HttpSession session(String id) {
        return Objects.requireNonNull(sessions.get(id), "the container has no live session of this id");
    }
}
