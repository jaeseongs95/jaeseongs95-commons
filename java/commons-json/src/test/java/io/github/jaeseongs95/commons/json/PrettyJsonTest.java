// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The committed form: two spaces, no space before a colon, an empty container on one line, a final newline. */
@VeridgerKind("UNIT")
class PrettyJsonTest {
    private static final String EXPECTED = "{\n  \"a\": 1,\n  \"b\": [\n    true,\n    null\n  ],\n  \"c\": {},\n  \"d\": []\n}\n";

    /** A null where the signature forbids it: growing a vector fills the new slot with null. */
    private static <T> T nullValue() {
        Vector<T> slot = new Vector<>();
        slot.setSize(1);
        return slot.getFirst();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0527")
    void aDocumentHasTheCommittedForm() {
        assertEquals(EXPECTED, PrettyJson.text(Json.MAPPER.readTree("{\"a\":1,\"b\":[true,null],\"c\":{},\"d\":[]}")));
        assertThrows(NullPointerException.class, () -> PrettyJson.text(nullValue()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0528")
    void customMapperOverloadFormatsWithCommittedPrinter() {
        JsonNode node = Json.MAPPER.readTree("{\"a\":1,\"b\":[true,null],\"c\":{},\"d\":[]}");
        JsonMapper custom = JsonMapper.builder().build();
        assertEquals(EXPECTED, PrettyJson.text(node, custom));
        assertThrows(NullPointerException.class, () -> PrettyJson.text(nullValue(), custom));
        assertThrows(NullPointerException.class, () -> PrettyJson.text(node, nullValue()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0529")
    void repeatedAndConcurrentCallsShareTheWriterCleanly() throws Exception {
        JsonNode node = Json.MAPPER.readTree("{\"a\":1,\"b\":[true,null],\"c\":{},\"d\":[]}");
        for (int i = 0; i < 10; i++) {
            assertEquals(EXPECTED, PrettyJson.text(node));
        }
        int threads = 8;
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Callable<String>> tasks = new ArrayList<>();
            for (int i = 0; i < threads * 4; i++) {
                tasks.add(() -> PrettyJson.text(node));
            }
            for (Future<String> future : pool.invokeAll(tasks)) {
                assertEquals(EXPECTED, future.get());
            }
        }
    }
}
