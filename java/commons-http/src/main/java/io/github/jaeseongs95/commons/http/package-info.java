// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * HTTP client building blocks: one deadline for a whole exchange and for a silent body, a header timeout for the JDK's client, downloads with checked redirects and a size limit,
 * requests to checked addresses only, the sign-ins that wait for a redirect to a loopback address, and the connections that the caller of a command has set up. Only
 * {@link io.github.jaeseongs95.commons.http.PinnedHttpGet} needs Apache HttpClient on the class path.
 */
@NullMarked
package io.github.jaeseongs95.commons.http;

import org.jspecify.annotations.NullMarked;
