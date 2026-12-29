// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.DoubleNode;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** The text the signatures and digests cover: one value has one text, the same bytes on every system and in every locale, whatever order its members came in. */
@VeridgerKind("UNIT")
class CanonicalJsonTest {
    @Test
    void aControlCharacterAndALoneSurrogateAreWrittenAsFourLowerCaseHexDigits() {
        JsonNode text = Json.MAPPER.valueToTree("a\u0001\u001f\u007f\ud800b\udfffcé");
        assertEquals("\"a\\u0001\\u001f\u007f\\ud800b\\udfffcé\"", CanonicalJson.of(text));
    }

    @Test
    void theShortEscapesAndAPairOfSurrogatesAreKept() {
        JsonNode text = Json.MAPPER.valueToTree("\b\f\n\r\t\"\\\ud83d\ude00");
        assertEquals("\"\\b\\f\\n\\r\\t\\\"\\\\\ud83d\ude00\"", CanonicalJson.of(text));
    }

    /** The members are in the order of their UTF-16 code units, at every depth, and the items of a list stay as they are. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0004")
    void theOrderOfTheMembersDoesNotChangeTheText() {
        assertEquals("{\"B\":[{\"x\":null,\"y\":true},2,1],\"a\":\"\",\"é\":{},\"한\":[]}", CanonicalJson.of(Json.MAPPER.readTree("""
                {"한": [], "a": "", "é": {}, "B": [{"y": true, "x": null}, 2, 1]}""")));
    }

    /** A number has the text ECMAScript gives the double it denotes, so 1, 1.0 and 1e0 are one value, and an integer no double can tell from its neighbour is that neighbour. */
    @ParameterizedTest
    @CsvSource({"1, 1", "1.0, 1", "1e0, 1", "-0.0, 0", "1.50, 1.5", "-12.25, -12.25", "9007199254740991, 9007199254740991", "9007199254740993, 9007199254740992",
            "100000000000000000000, 100000000000000000000", "1e21, 1e+21", "1.5e300, 1.5e+300", "0.000001, 0.000001", "0.0000001, 1e-7", "0.00000125, 0.00000125", "5e-324, 5e-324"})
    void aNumberIsTheDoubleItDenotes(String written, String text) {
        assertEquals(text, CanonicalJson.of(Json.MAPPER.readTree(written)));
    }

    @Test
    void whatIsNoFiniteNumberHasNoText() {
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(DoubleNode.valueOf(Double.POSITIVE_INFINITY)));
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(DoubleNode.valueOf(Double.NaN)));
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(Json.MAPPER.readTree("1e400")));
    }
}
