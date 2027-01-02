// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** {@link JsonRecords} replaces one field and leaves the text and order of the others. */
@VeridgerKind("UNIT")
class JsonRecordsTest {
    private enum State {
        DONE;

        @Override
        public String toString() {
            return "label:done";
        }
    }

    private final JsonRecords records = new JsonRecords(JsonMapper.builder().build());
    private static final String DOCUMENT = "{\"z\":1.500,\"state\":\"NEW\",\"a\":123456789012345678901234567890.1,\"revision\":1,\"active\":false}";

    @Test
    @VeridgerCase("CF-TC-UNIT-0812")
    void theOtherFieldsKeepTheirOrderAndTheirNumbers() {
        assertEquals(
                "{\"z\":1.500,\"state\":\"DONE\",\"a\":123456789012345678901234567890.1,\"revision\":1,\"active\":false}",
                records.withEnum(DOCUMENT, "state", State.DONE));
        assertEquals(
                "{\"z\":1.500,\"state\":\"NEW\",\"a\":123456789012345678901234567890.1,\"revision\":2,\"active\":false}",
                records.withLong(DOCUMENT, "revision", 2));
        assertEquals(
                "{\"z\":1.500,\"state\":\"NEW\",\"a\":123456789012345678901234567890.1,\"revision\":1,\"active\":true}",
                records.withBoolean(DOCUMENT, "active", true));
        assertEquals(
                "{\"z\":1.500,\"state\":\"x\",\"a\":123456789012345678901234567890.1,\"revision\":1,\"active\":false}",
                records.withText(DOCUMENT, "state", "x"));
        assertEquals(
                "{\"z\":1.500,\"state\":null,\"a\":123456789012345678901234567890.1,\"revision\":1,\"active\":false}",
                records.withText(DOCUMENT, "state", null));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0813")
    void aTextThatIsNoJsonDocumentIsRefused() {
        assertThrows(JacksonException.class, () -> records.withLong("{\"a\":", "revision", 1));
        assertThrows(IllegalArgumentException.class, () -> records.withLong("[1]", "revision", 1));
        assertThrows(IllegalArgumentException.class, () -> records.withText("\"plain\"", "a", "b"));
        assertThrows(IllegalArgumentException.class, () -> records.withEnum("123", "state", State.DONE));
        assertThrows(IllegalArgumentException.class, () -> records.withBoolean("null", "active", true));
        assertThrows(IllegalArgumentException.class, () -> records.withLong(nullValue(), "revision", 1));
        assertThrows(NullPointerException.class, () -> records.withEnum(DOCUMENT, nullValue(), State.DONE));
        assertThrows(NullPointerException.class, () -> records.withEnum(DOCUMENT, "state", nullValue()));
        assertThrows(NullPointerException.class, () -> records.withLong(DOCUMENT, nullValue(), 1L));
        assertThrows(NullPointerException.class, () -> records.withBoolean(DOCUMENT, nullValue(), true));
        assertThrows(NullPointerException.class, () -> records.withText(DOCUMENT, nullValue(), "x"));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }
}
