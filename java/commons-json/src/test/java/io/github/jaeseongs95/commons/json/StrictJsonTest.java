// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Vector;

import org.jspecify.annotations.Nullable;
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

    /** A null where the signature forbids it: growing a vector fills the new slot with null. */
    private static <T> T nullValue() {
        Vector<T> slot = new Vector<>();
        slot.setSize(1);
        return slot.getFirst();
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
    @CsvSource({"true, false, false, false", "false, true, false, false", "false, false, true, false", "false, false, false, true", "true, true, true, true", "false, false, false, false"})
    void eachRefusalIsChosenOnItsOwn(boolean unknown, boolean duplicate, boolean scalar, boolean otherTypes) {
        JsonMapper mapper = StrictJson.of(JsonMapper.builder().build(), new StrictJson.Strictness(unknown, duplicate, scalar, otherTypes));

        assertRefusedOnlyWhen(unknown, mapper, "{\"other\":1}");
        assertRefusedOnlyWhen(duplicate, mapper, "{\"text\":\"a\",\"text\":\"b\"}");
        assertRefusedOnlyWhen(scalar, mapper, "{\"integer\":\"3\"}");
        assertRefusedOnlyWhen(otherTypes, mapper, "{\"text\":5}");
    }

    // TODO-CASE unknown members and scalar conversions are refused while the other conversions stay as the base mapper has them
    @Test
    void scalarConversionIsRefusedWithoutTheOtherRefusals() {
        JsonMapper mapper = StrictJson.of(JsonMapper.builder().build(), new StrictJson.Strictness(true, false, true, false));

        assertThrows(JacksonException.class, () -> mapper.readValue("{\"integer\":\"3\"}", Input.class));
        assertThrows(JacksonException.class, () -> mapper.readValue("{\"integer\":3.5}", Input.class));
        assertThrows(JacksonException.class, () -> mapper.readValue("{\"flag\":\"true\"}", Input.class));
        assertThrows(JacksonException.class, () -> mapper.readValue("{\"other\":1}", Input.class));
        assertEquals("5", mapper.readValue("{\"text\":5}", Input.class).text());
        assertEquals(Instant.ofEpochSecond(5), mapper.readValue("{\"instant\":5}", Input.class).instant());
        assertEquals("b", mapper.readValue("{\"text\":\"a\",\"text\":\"b\"}", Input.class).text());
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

    private record Times(Instant instant, OffsetDateTime offset, LocalDate day, Duration duration, Month month, Date date, List<@Nullable Instant> instants) {
    }

    // TODO-CASE a date or time is read from a JSON text alone, never from a number, an array, an object or a boolean
    @ParameterizedTest
    @ValueSource(strings = {
        "{\"instant\":5}", "{\"instant\":1.5}", "{\"instant\":[]}", "{\"instant\":{}}", "{\"offset\":5}", "{\"day\":5}", "{\"day\":[2026,1,2]}",
        "{\"duration\":5}", "{\"month\":5}", "{\"date\":5}", "{\"date\":true}", "{\"instants\":[5]}"})
    void aDateOrTimeIsReadFromATextAlone(String json) {
        assertThrows(JacksonException.class, () -> STRICT.readValue(json, Times.class));
    }

    // TODO-CASE the texts of dates and times are read as before, and a mapper without the refusal still takes numbers
    @Test
    void theTextsOfDatesAndTimesAreRead() {
        Times read = STRICT.readValue("{\"instant\":\"2026-01-02T03:04:05Z\",\"offset\":\"2026-01-02T03:04:05+09:00\",\"day\":\"2026-01-02\","
                + "\"duration\":\"PT1S\",\"month\":\"JANUARY\",\"date\":\"2026-01-02T03:04:05Z\",\"instants\":[\"2026-01-02T03:04:05Z\",null]}", Times.class);
        Instant instant = Instant.parse("2026-01-02T03:04:05Z");

        assertEquals(new Times(instant, OffsetDateTime.parse("2026-01-02T03:04:05+09:00").withOffsetSameInstant(read.offset().getOffset()),
                LocalDate.of(2026, 1, 2), Duration.ofSeconds(1), Month.JANUARY, Date.from(instant), Arrays.asList(instant, null)), read);
        JsonMapper lenient = StrictJson.of(JsonMapper.builder().build(), new StrictJson.Strictness(true, true, true, false));
        assertEquals(Instant.ofEpochSecond(5), lenient.readValue("{\"instant\":5}", Times.class).instant());
    }
}
