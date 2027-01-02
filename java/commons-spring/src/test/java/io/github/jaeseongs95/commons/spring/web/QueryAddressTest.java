// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class QueryAddressTest {

    // TODO-CASE An address writes its parameters in order, leaves blank ones out, repeats a list and encodes what would change the meaning of a query.
    @Test
    void parametersAreWrittenAndEncoded() {
        Map<String, @Nullable Object> parameters = new LinkedHashMap<>();
        parameters.put("project", "p1");
        parameters.put("owner", "");
        parameters.put("none", null);
        parameters.put("zone", "Etc/GMT+4");
        parameters.put("session", "a&b=c d");
        parameters.put("scope", List.of("issue", " ", "task"));

        assertThat(QueryAddress.of("/items", parameters)).isEqualTo("/items?project=p1&zone=Etc/GMT%2B4&session=a%26b%3Dc%20d&scope=issue&scope=task");
        assertThat(QueryAddress.of("/items", Map.of())).isEqualTo("/items");
    }
}
