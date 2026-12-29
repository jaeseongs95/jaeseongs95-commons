// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** {@link JsonRecords} replaces one field and leaves the text of the others. */
class JsonRecordsTest {
    private enum State { DONE }

    private final JsonRecords records = new JsonRecords(JsonMapper.builder().build());
    private static final String DOCUMENT = "{\"z\":1.500,\"state\":\"NEW\",\"a\":123456789012345678901234567890.1,\"revision\":1}";

    @Test
    void theOtherFieldsKeepTheirOrderAndTheirNumbers() {
        assertEquals("{\"z\":1.500,\"state\":\"DONE\",\"a\":123456789012345678901234567890.1,\"revision\":1}", records.withState(DOCUMENT, State.DONE));
        assertEquals("{\"z\":1.500,\"state\":\"NEW\",\"a\":123456789012345678901234567890.1,\"revision\":2}", records.withRevision(DOCUMENT, 2));
        assertEquals("{\"z\":1.500,\"state\":\"x\",\"a\":123456789012345678901234567890.1,\"revision\":1}", records.withText(DOCUMENT, "state", "x"));
    }

    @Test
    void aTextThatIsNoJsonDocumentIsRefused() {
        assertThrows(JacksonException.class, () -> records.withRevision("{\"a\":", 1));
        assertThrows(ClassCastException.class, () -> records.withRevision("[1]", 1));
    }
}
