// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.base.Patch;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.json.JsonMapper;
import org.veridger.adapter.junit5.VeridgerKind;

/** A member of an edit that is missing or {@code null} is not mentioned; any other value sets it, read as the type of the patch. */
@VeridgerKind("UNIT")
class NullMeansAbsentTest {
    private static final JsonMapper STRICT = StrictJson.of(Json.MAPPER, StrictJson.Strictness.ALL);

    private record Edit(
            @JsonDeserialize(using = NullMeansAbsent.class) Patch<String> title,
            @JsonDeserialize(using = NullMeansAbsent.class) Patch<Long> count,
            @JsonDeserialize(using = NullMeansAbsent.class) Patch<Instant> due,
            @JsonDeserialize(using = NullMeansAbsent.class) Patch<List<String>> tags) {
    }

    // TODO-CASE a value sets a patch and is read as the type argument of the patch, an empty text included
    @Test
    void aValueSetsThePatchAsItsType() {
        assertEquals(new Edit(Patch.set("a"), Patch.set(3L), Patch.set(Instant.parse("2027-01-02T03:04:05Z")), Patch.set(List.of("x", "y"))),
                STRICT.readValue("{\"title\":\"a\",\"count\":3,\"due\":\"2027-01-02T03:04:05Z\",\"tags\":[\"x\",\"y\"]}", Edit.class));
        assertEquals(Patch.set(""), STRICT.readValue("{\"title\":\"\"}", Edit.class).title());
    }

    // TODO-CASE a member that is missing or a JSON null is a patch that does not mention the field
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"title\":null,\"count\":null,\"due\":null,\"tags\":null}"})
    void aMissingOrNullMemberIsNotMentioned(String json) {
        assertEquals(new Edit(Patch.absent(), Patch.absent(), Patch.absent(), Patch.absent()), STRICT.readValue(json, Edit.class));
    }

    // TODO-CASE a value of another JSON type than the patch holds is refused by a strict mapper
    @ParameterizedTest
    @ValueSource(strings = {"{\"title\":5}", "{\"title\":true}", "{\"count\":\"3\"}", "{\"count\":1.5}", "{\"due\":5}", "{\"tags\":\"x\"}", "{\"tags\":[5]}"})
    void aValueOfAnotherTypeIsRefused(String json) {
        assertThrows(JacksonException.class, () -> STRICT.readValue(json, Edit.class));
    }
}
