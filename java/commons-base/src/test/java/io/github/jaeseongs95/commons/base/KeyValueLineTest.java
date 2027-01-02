// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import io.github.jaeseongs95.commons.base.KeyValueLine.Pair;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a person typed stands in a line of pairs as one value. */
@VeridgerKind("UNIT")
class KeyValueLineTest {
    private static final Set<String> TO_THE_END = Set.of("reason", "note");

    // TODO-CASE a typed value ends at its own closing quote: quotes, backslashes and line breaks start no other pair
    @Test
    void aTypedValueStaysOneValue() {
        assertEquals("\"Release 1.0\"", KeyValueLine.quoted("Release 1.0"));
        assertEquals("\"\"", KeyValueLine.quoted(""));
        assertEquals("\"x\\\" new_name=\\\"y\"", KeyValueLine.quoted("x\" new_name=\"y"));
        assertEquals("\"C:\\\\\"", KeyValueLine.quoted("C:\\"));
        assertEquals("\"one\\u000Atwo\\u202E\"", KeyValueLine.quoted("one\ntwo\u202E"));
        assertEquals("\"출시 🚀\"", KeyValueLine.quoted("출시 🚀"));
    }

    // TODO-CASE a stored line is taken apart into its pairs, and a text that is no list of pairs stays whole
    @Test
    void aLineIsTakenApart() {
        String typed = "x\" new_name=\"y\none";

        assertEquals(List.of(new Pair("client_name", typed), new Pair("redirects", "2")),
                KeyValueLine.pairs("client_name=" + KeyValueLine.quoted(typed) + " redirects=2", TO_THE_END));
        assertEquals(List.of(new Pair("scope", "read"), new Pair("reason", "it was active=false all along")),
                KeyValueLine.pairs("scope=read reason=it was active=false all along", TO_THE_END));
        assertEquals(List.of(new Pair("label", "cut off by the len")), KeyValueLine.pairs("label=\"cut off by the len", TO_THE_END));
        for (String whole : List.of("issued", "revoked by the owner", "label=\"a\"b")) {
            assertEquals(List.of(new Pair("", whole)), KeyValueLine.pairs(whole, TO_THE_END));
        }
        assertEquals(List.of(), KeyValueLine.pairs(null, TO_THE_END));
    }
}
