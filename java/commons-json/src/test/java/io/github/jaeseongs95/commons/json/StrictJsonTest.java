// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A member takes the JSON type its record states and no other. */
@VeridgerKind("UNIT")
class StrictJsonTest {
    private static final JsonMapper STRICT = StrictJson.of(Json.MAPPER, StrictJson.Strictness.ALL);

    private enum Kind {
        FIRST
    }

    private record Input(String text, Long integer, Double fraction, Boolean flag, Instant instant, List<String> items, Kind kind) {
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0530")
    void eachMemberTakesItsOwnType() {
        assertEquals(new Input("5", 3L, 1.5, true, Instant.parse("2026-01-02T03:04:05.006Z"), List.of("a", " "), Kind.FIRST),
                STRICT.readValue("{\"text\":\"5\",\"integer\":3,\"fraction\":1.5,\"flag\":true,\"instant\":\"2026-01-02T03:04:05.006Z\",\"items\":[\"a\",\" \"],\"kind\":\"FIRST\"}", Input.class));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0531")
    @ValueSource(strings = {
        "{\"text\":5}", "{\"text\":1.5}", "{\"text\":true}",
        "{\"integer\":\"3\"}", "{\"integer\":\"\"}", "{\"integer\":\" \"}", "{\"integer\":3.0}", "{\"integer\":3.5}", "{\"integer\":true}",
        "{\"fraction\":\"1.5\"}", "{\"fraction\":\"\"}", "{\"fraction\":\" \"}", "{\"fraction\":true}",
        "{\"flag\":\"true\"}", "{\"flag\":\"\"}", "{\"flag\":\" \"}", "{\"flag\":1}", "{\"flag\":0.0}",
        "{\"instant\":\"\"}", "{\"instant\":\" \"}", "{\"instant\":\"not-an-instant\"}", "{\"instant\":true}",
        "{\"items\":\"a\"}", "{\"items\":[5]}", "{\"items\":[1.5]}", "{\"items\":[true]}", "{\"kind\":0}"})
    void aValueOfAnotherTypeIsNotConverted(String json) {
        assertThrows(JacksonException.class, () -> STRICT.readValue(json, Input.class));
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0532")
    void theSettingsOfTheGivenMapperAreKept() {
        assertThrows(JacksonException.class, () -> STRICT.readValue("{} {}", Input.class));
        assertThrows(NullPointerException.class, () -> StrictJson.of(nullValue(), StrictJson.Strictness.ALL));
        assertThrows(NullPointerException.class, () -> StrictJson.of(Json.MAPPER, nullValue()));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0037")
    @CsvSource({"true, false, false", "false, true, false", "false, false, true", "true, true, true", "false, false, false"})
    void eachRefusalIsChosenOnItsOwn(boolean unknown, boolean duplicate, boolean coercion) {
        JsonMapper mapper = StrictJson.of(JsonMapper.builder().build(), new StrictJson.Strictness(unknown, duplicate, coercion));

        assertRefusedOnlyWhen(unknown, mapper, "{\"other\":1}");
        assertRefusedOnlyWhen(duplicate, mapper, "{\"text\":\"a\",\"text\":\"b\"}");
        assertRefusedOnlyWhen(coercion, mapper, "{\"text\":5}");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0038")
    void theSharedMapperRefusesADuplicateName() {
        assertThrows(JacksonException.class, () -> Json.MAPPER.readTree("{\"a\":1,\"a\":2}"));
        assertThrows(JacksonException.class, () -> Json.MAPPER.readTree("[{\"b\":{\"a\":1,\"a\":1}}]"));
        assertThrows(JacksonException.class, () -> Json.MAPPER.readValue("{\"text\":\"a\",\"text\":\"b\"}", Input.class));
    }

    private static void assertRefusedOnlyWhen(boolean refused, JsonMapper mapper, String json) {
        if (refused) {
            assertThrows(JacksonException.class, () -> mapper.readValue(json, Input.class));
        } else {
            assertDoesNotThrow(() -> mapper.readValue(json, Input.class));
        }
    }
}
