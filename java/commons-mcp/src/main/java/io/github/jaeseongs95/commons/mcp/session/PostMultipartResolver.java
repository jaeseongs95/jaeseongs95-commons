// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpMethod;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;

/**
 * Reads parts only from a {@code POST}, the one method that the server takes multipart requests with: the body of a plain upload
 * is stored as sent, also when it names a multipart type.
 * Register it as the bean {@code multipartResolver}, the name that the dispatcher servlet looks for.
 */
public class PostMultipartResolver extends StandardServletMultipartResolver {

    /** A resolver with the settings of the standard one. */
    public PostMultipartResolver() {
    }

    @Override
    public boolean isMultipart(HttpServletRequest request) {
        return HttpMethod.POST.matches(request.getMethod()) && super.isMultipart(request);
    }
}
