// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import org.springframework.web.servlet.function.ServerRequest;

/** Tells who sent a request. The request is already authenticated: this names its caller and refuses nothing. */
@FunctionalInterface
public interface Callers {

    /**
     * The caller of the request, asked on the thread that handles it.
     *
     * @param request the request
     * @return the caller
     */
    Caller of(ServerRequest request);
}
