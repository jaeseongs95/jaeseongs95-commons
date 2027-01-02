// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.util.HtmlUtils;

import jakarta.servlet.http.HttpServletResponse;

import io.github.jaeseongs95.commons.base.LocalAddress;

/**
 * A page that moves the browser on to a page of this application from this site, with a meta refresh and a link. It answers a request that came from another site, such as the callback of an
 * identity provider: after a redirect the browser would still count the navigation as cross-site and leave a {@code SameSite=Strict} cookie out, while the navigation this page starts is one
 * of this site.
 */
public final class SameSiteContinuePage {
    private SameSiteContinuePage() {
    }

    /**
     * Writes the page with status 200. Every text is escaped.
     *
     * @param response the response, of which nothing has been written
     * @param locale the language of the texts
     * @param target where to go: an address of this application ({@link LocalAddress#isLocal}); its length is the caller's concern
     * @param title the title and heading of the page
     * @param linkText the text of the link for a browser that does not refresh
     * @param cacheControl the value of the {@code Cache-Control} header
     * @throws IOException when the response cannot be written
     * @throws IllegalArgumentException when {@code target} is no address of this application
     * @throws NullPointerException when an argument is null
     */
    public static void write(HttpServletResponse response, Locale locale, String target, String title, String linkText, String cacheControl) throws IOException {
        Objects.requireNonNull(response, "response");
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(linkText, "linkText");
        Objects.requireNonNull(cacheControl, "cacheControl");
        if (!LocalAddress.isLocal(target, Integer.MAX_VALUE)) {
            throw new IllegalArgumentException("target must be an address of this application");
        }
        String href = escape(target);
        String heading = escape(title);
        String page = "<!DOCTYPE html><html lang=\"" + escape(locale.toLanguageTag()) + "\"><head><meta charset=\"utf-8\"><meta http-equiv=\"refresh\" content=\"0;url=" + href + "\">"
                + "<title>" + heading + "</title></head><body><main><h1>" + heading + "</h1><p><a href=\"" + href + "\">" + escape(linkText) + "</a></p></main></body></html>";
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(MediaType.TEXT_HTML_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader(HttpHeaders.CACHE_CONTROL, cacheControl);
        response.getWriter().write(page);
    }

    private static String escape(String text) {
        return HtmlUtils.htmlEscape(text, StandardCharsets.UTF_8.name());
    }
}
