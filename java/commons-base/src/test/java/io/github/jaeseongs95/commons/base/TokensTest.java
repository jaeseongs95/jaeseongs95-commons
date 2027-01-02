// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Closed sets read by wire token or by constant name. */
@VeridgerKind("UNIT")
class TokensTest {
    private enum Plain {
        FIRST, SECOND
    }

    private enum Wired implements Token {
        ONE("one"), TWO("two");

        private final String token;

        Wired(String token) {
            this.token = token;
        }

        @Override
        public String token() {
            return token;
        }
    }

    // TODO-CASE a constant is found by its exact wire token and the allowed tokens are listed in order
    @Test
    void byWireToken() {
        assertEquals(Optional.of(Wired.TWO), Tokens.find("two", Wired.values()));
        assertEquals(Optional.empty(), Tokens.find("TWO", Wired.values()));
        assertEquals(Optional.empty(), Tokens.find(null, Wired.values()));
        assertEquals(List.of("one", "two"), Tokens.allowed(Wired.values()));
    }

    // TODO-CASE a constant is found by its exact constant name
    @Test
    void byConstantName() {
        assertEquals(Optional.of(Plain.SECOND), Tokens.findByName("SECOND", Plain.values()));
        assertEquals(Optional.empty(), Tokens.findByName("second", Plain.values()));
        assertEquals(Optional.empty(), Tokens.findByName(null, Plain.values()));
    }
}
