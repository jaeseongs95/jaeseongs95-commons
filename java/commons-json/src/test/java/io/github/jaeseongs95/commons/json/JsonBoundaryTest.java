// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import tools.jackson.core.JacksonException;

@VeridgerKind("SEC")
class JsonBoundaryTest {
    /** One document is one value: a second one behind it is not dropped in silence. */
    @Test
    @VeridgerCase("CF-TC-SEC-0115")
    void aDocumentWithSomethingBehindItIsRefused() {
        assertThrows(JacksonException.class, () -> Json.MAPPER.readTree("{} {}"));
    }
}
