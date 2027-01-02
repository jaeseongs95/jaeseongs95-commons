// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServletServerHttpRequest;

/**
 * The one answer to whether a request is a browser that navigates, and so gets a page or a redirect, or a client that gets a problem. A security chain and the error pages
 * of an application both ask here, so that they cannot disagree. Needs spring-web and the servlet API on the class path.
 */
public final class BrowserNavigation {
    private static final Logger LOG = LoggerFactory.getLogger(BrowserNavigation.class);

    private BrowserNavigation() {
    }

    /**
     * Whether the request names {@code text/html} in its {@code Accept} header with a quality above zero. A wildcard does not count, {@code text/html;q=0} says that HTML is
     * not acceptable (RFC 9110, section 12.4.2), and a header that is none of media types names no page.
     *
     * @param request the request
     * @return {@code true} for a browser that navigates
     */
    public static boolean navigates(HttpServletRequest request) {
        try {
            return new ServletServerHttpRequest(request).getHeaders().getAccept().stream()
                    .anyMatch(type -> MediaType.TEXT_HTML.equalsTypeAndSubtype(type) && type.getQualityValue() > 0);
        } catch (InvalidMediaTypeException invalid) {
            LOG.debug("a malformed Accept header names no page", invalid);
            return false;
        }
    }
}
