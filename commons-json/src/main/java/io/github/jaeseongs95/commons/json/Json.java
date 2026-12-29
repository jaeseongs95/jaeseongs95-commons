// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** The shared mapper. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Json {
    /**
     * A constant and not a bean, so that code without a dependency injection container can use it. It refuses a document with something behind its first value, and
     * what shares it shares one configuration, so the bytes it writes come from one place.
     */
    public static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
}
