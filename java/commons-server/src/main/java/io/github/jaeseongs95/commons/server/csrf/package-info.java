// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * CSRF protection of servlet chains on Spring Security's CSRF filter: the rule of allowed origins, tokens that are stored nowhere, a token for a page only, and the refusal of a caller with a
 * bearer token. Needs {@code org.springframework.security:spring-security-web}, which this module does not bring.
 */
@NullMarked
package io.github.jaeseongs95.commons.server.csrf;

import org.jspecify.annotations.NullMarked;
