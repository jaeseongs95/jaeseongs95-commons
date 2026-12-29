// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The committed form: two spaces, no space before a colon, an empty container on one line, a final newline. */
class PrettyJsonTest {
    @Test
    void aDocumentHasTheCommittedForm() {
        assertEquals("{\n  \"a\": 1,\n  \"b\": [\n    true,\n    null\n  ],\n  \"c\": {},\n  \"d\": []\n}\n",
                PrettyJson.text(Json.MAPPER.readTree("{\"a\":1,\"b\":[true,null],\"c\":{},\"d\":[]}")));
    }
}
