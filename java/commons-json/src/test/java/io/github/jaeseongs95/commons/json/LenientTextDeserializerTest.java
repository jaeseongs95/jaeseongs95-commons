// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.assertj.core.api.Assertions.assertThat;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.json.JsonMapper;

@VeridgerKind("UNIT")
class LenientTextDeserializerTest {

    private record Host(@JsonDeserialize(using = LenientTextDeserializer.class) @Nullable String id, String after) {
    }

    private final JsonMapper mapper = JsonMapper.builder().build();

    // TODO-CASE A text is read, and a value of another type counts as absent without disturbing what follows it.
    @Test
    void anythingButATextIsAbsent() {
        assertThat(mapper.readValue("{\"id\":\"x\",\"after\":\"a\"}", Host.class)).isEqualTo(new Host("x", "a"));
        for (String value : new String[] {"7", "true", "{\"a\":[1,{\"b\":2}]}", "[1,[2]]", "null"}) {
            assertThat(mapper.readValue("{\"id\":" + value + ",\"after\":\"a\"}", Host.class)).as(value).isEqualTo(new Host(null, "a"));
        }
    }
}
