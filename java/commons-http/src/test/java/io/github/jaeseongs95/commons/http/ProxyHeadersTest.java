// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ProxyHeadersTest {

    // TODO-CASE Excluded headers, those a Connection header names and pseudo-headers are not passed on, in any letter case; the others keep their order and values.
    @Test
    void theHeadersOfTheConnectionStay() {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put(":status", List.of("200"));
        headers.put("Content-Type", List.of("a/b"));
        headers.put("connection", List.of("close, X-One", "x-two"));
        headers.put("x-one", List.of("1"));
        headers.put("X-Two", List.of("2"));
        headers.put("AUTHORIZATION", List.of("secret"));
        headers.put("Accept", List.of("a", "b"));

        Map<String, List<String>> passed = ProxyHeaders.forwardable(headers, Set.of("Connection", "Authorization"));

        assertThat(passed).containsExactly(Map.entry("Content-Type", List.of("a/b")), Map.entry("Accept", List.of("a", "b")));
    }
}
