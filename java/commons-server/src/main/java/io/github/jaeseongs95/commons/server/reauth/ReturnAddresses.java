// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.reauth;

import java.security.SecureRandom;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionBindingEvent;
import jakarta.servlet.http.HttpSessionBindingListener;

import io.github.jaeseongs95.commons.base.LocalAddress;
import io.github.jaeseongs95.commons.base.RandomText;

/**
 * The addresses to return to after a redirect through another site, such as the sign-in of an identity provider, kept on the server. What travels with the redirect (a cookie, a state) carries only
 * the short key that {@link #keep} returns, so an address of any length comes back whole. The address is an attribute of the HTTP session it was kept in and lives as long as that at most. It is
 * found by its key alone, so also by a callback from another site that brings no {@code SameSite=Strict} session cookie.
 *
 * <p>The key finds the address in this process only, as the session attribute that holds it does: a restart, or a callback that reaches another server, finds nothing. The container must call
 * {@link HttpSessionBindingListener} (the Servlet specification), which is how an address is forgotten with its session.
 *
 * <p>The key is a bearer of the address: pass it only where it is protected against change, such as a sealed cookie.
 */
@Slf4j
public final class ReturnAddresses {
    private static final int KEY_BYTES = 16;

    private final String attributePrefix;
    private final int maxLength;
    private final SecureRandom random;
    private final Map<String, Kept> open = new ConcurrentHashMap<>();

    /** One address, as the session holds it. */
    private final class Kept implements HttpSessionBindingListener {
        private final String key;
        private final String address;
        private volatile @Nullable HttpSession session;

        private Kept(String key, String address) {
            this.key = key;
            this.address = address;
        }

        @Override
        public void valueBound(HttpSessionBindingEvent event) {
            session = event.getSession();
            open.put(key, this);
        }

        @Override
        public void valueUnbound(HttpSessionBindingEvent event) {
            open.remove(key, this);
        }
    }

    /**
     * Creates the store.
     *
     * @param attributePrefix the start of the names of the session attributes; not blank
     * @param maxLength the most {@code char} units of an address, or null for no limit; positive
     * @param random makes the keys
     * @throws IllegalArgumentException when the prefix is blank or {@code maxLength} is less than 1
     * @throws NullPointerException when {@code attributePrefix} or {@code random} is null
     */
    public ReturnAddresses(String attributePrefix, @Nullable Integer maxLength, SecureRandom random) {
        if (attributePrefix.isBlank()) {
            throw new IllegalArgumentException("attributePrefix must not be blank.");
        }
        if (maxLength != null && maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be positive: " + maxLength);
        }
        this.attributePrefix = attributePrefix;
        this.maxLength = maxLength == null ? Integer.MAX_VALUE : maxLength;
        this.random = Objects.requireNonNull(random, "random");
    }

    /**
     * Keeps an address in the session.
     *
     * @param session the session that asked for the redirect
     * @param address an address of this application ({@link LocalAddress#isLocal}) within the limit
     * @return the key that finds it, 22 URL-safe characters
     * @throws IllegalArgumentException when the address is none of this application or longer than the limit; nothing is kept
     * @throws IllegalStateException when the session has ended
     */
    public String keep(HttpSession session, String address) {
        if (!LocalAddress.isLocal(address, maxLength)) {
            throw new IllegalArgumentException("address must be an address of this application of at most " + maxLength + " characters");
        }
        String key = RandomText.base64Url(random, KEY_BYTES);
        session.setAttribute(attributePrefix + ".returnTo." + key, new Kept(key, address));
        return key;
    }

    /**
     * Takes the address of a key: it is returned once.
     *
     * @param key what {@link #keep} returned, or null
     * @return the address, or empty for null, an unknown or used key, and an ended session
     */
    public Optional<String> take(@Nullable String key) {
        Kept kept = key == null ? null : open.remove(key);
        if (kept == null) {
            return Optional.empty();
        }
        HttpSession session = kept.session;
        if (session != null) {
            try {
                session.removeAttribute(attributePrefix + ".returnTo." + kept.key);
            } catch (IllegalStateException ended) {
                LOG.debug("The session of a return address ended while it was taken; its attributes are gone with it", ended);
            }
        }
        return Optional.of(kept.address);
    }
}
