// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@VeridgerKind("UNIT")
class ShapedJsonTest {

    private final JsonMapper mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private record Event(String name) {
    }

    private @org.jspecify.annotations.Nullable Event read(String json) {
        return ShapedJson.read(mapper, json.getBytes(StandardCharsets.UTF_8), Event.class);
    }

    // TODO-CASE A document of the expected shape is bound.
    @Test
    void aDocumentOfTheShapeIsBound() {
        assertThat(read("{\"name\":\"a\"}")).isEqualTo(new Event("a"));
    }

    // TODO-CASE One valid JSON value of another shape, null or nothing at all is no value.
    @Test
    void anotherShapeIsNoValue() {
        for (String json : new String[] {"[1]", "7", "\"a\"", "null", ""}) {
            assertThat(read(json)).as(json).isNull();
        }
    }

    // TODO-CASE Bytes that are not exactly one valid JSON document are refused.
    @Test
    void brokenJsonIsRefused() {
        for (String json : new String[] {"{\"name\":", "[1] [2]", "{\"name\":\"a\"} x", "[1,]"}) {
            assertThatThrownBy(() -> read(json)).as(json).isInstanceOf(JacksonException.class);
        }
    }
}
