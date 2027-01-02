// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

import io.github.jaeseongs95.commons.base.VisibleText;

/**
 * The rule for an http or https address of another program, in a setting, in a text that becomes a link, or in the answer of another server: it has a host, no user
 * information (a password in an address would be shown and logged), no backslash (a browser reads it as a slash) and no character that a one-line text may not hold.
 * Remote http is allowed, unlike in {@code io.github.jaeseongs95.commons.base.WebAddress}, which judges the addresses a secret is sent to. Neither method throws for an
 * address or logs it, so a caller can say what is wrong without printing it.
 */
public final class LinkAddress {
    private LinkAddress() {
    }

    /**
     * Whether an address may be the target of a link. Blanks around it do not count, and characters that a browser escapes by itself are fine.
     *
     * @param address the address, or {@code null}
     * @return {@code true} for a usable address
     */
    public static boolean isUsable(@Nullable String address) {
        if (!StringUtils.hasText(address)) {
            return false;
        }
        String text = address.strip();
        if (text.indexOf('\\') >= 0 || VisibleText.firstDisallowed(text, false) >= 0) {
            return false;
        }
        try {
            UriComponents parts = UriComponentsBuilder.fromUriString(text).build();
            String scheme = parts.getScheme();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) && StringUtils.hasText(parts.getHost()) && parts.getUserInfo() == null;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    /**
     * The address as the {@link URI} a request goes to. Unlike a link, a request needs the syntax of a URI to the letter: a {@code %} always starts an escape, and there
     * is no blank.
     *
     * @param address the address, or {@code null}
     * @return the target, or empty when no request can go there
     */
    public static Optional<URI> requestTarget(@Nullable String address) {
        return Optional.ofNullable(address).filter(LinkAddress::isUsable).flatMap(LinkAddress::uri);
    }

    private static Optional<URI> uri(String address) {
        try {
            URI target = new URI(address);
            return target.getHost() == null ? Optional.empty() : Optional.of(target);
        } catch (URISyntaxException malformed) {
            return Optional.empty();
        }
    }
}
