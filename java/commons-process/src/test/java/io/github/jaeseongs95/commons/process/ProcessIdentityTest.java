// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ProcessIdentityTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0849")
    void verifiableOnlyWhenStartTimeIsPresent() {
        Instant started = Instant.parse("2026-01-01T00:00:00Z");
        ProcessIdentity withStart = new ProcessIdentity(42L, started);
        assertEquals(42L, withStart.pid());
        assertEquals(started, withStart.startedAt());
        assertTrue(withStart.verifiable());

        ProcessIdentity withoutStart = ProcessIdentity.withoutStartTime(42L);
        assertEquals(42L, withoutStart.pid());
        assertNull(withoutStart.startedAt());
        assertFalse(withoutStart.verifiable());
    }
}
