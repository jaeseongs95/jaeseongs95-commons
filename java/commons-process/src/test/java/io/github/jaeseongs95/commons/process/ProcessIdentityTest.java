// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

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

    // TODO-CASE The identity of this process finds it again, and another start time or another account does not.
    @Test
    void aReusedIdOrAnotherAccountIsNotTheProcess() {
        ProcessIdentity own = ProcessIdentity.of(ProcessHandle.current()).orElseThrow();
        Instant started = Objects.requireNonNull(own.startedAt(), "the platform tells the start of the process");
        String account = ProcessAccount.name().orElseThrow();

        assertEquals(Optional.of(ProcessHandle.current()), own.running(account, Duration.ZERO));
        assertEquals(Optional.empty(), new ProcessIdentity(own.pid(), started.plusMillis(1)).running(account, Duration.ZERO));
        assertTrue(new ProcessIdentity(own.pid(), started.plusMillis(1)).running(account, Duration.ofMillis(1)).isPresent());
        assertEquals(Optional.empty(), new ProcessIdentity(own.pid(), started.minusSeconds(60)).running(account, Duration.ZERO));
        assertEquals(Optional.empty(), new ProcessIdentity(own.pid(), Instant.EPOCH).running(account, Duration.ZERO));
        assertEquals(Optional.empty(), own.running(account + "-another", Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> own.running(account, Duration.ofMillis(-1)));
    }

    // TODO-CASE An account the system does not tell passes, and an unknown start counts only with a confirmed account.
    @Test
    void anUnknownAccountOrStartIsJudgedByTheOtherFact() {
        Instant started = Instant.parse("2026-01-01T00:00:00Z");
        ProcessIdentity known = new ProcessIdentity(42L, started);
        ProcessIdentity unknown = ProcessIdentity.withoutStartTime(42L);

        assertTrue(known.matches(null, started, "me", Duration.ZERO));
        assertFalse(known.matches(null, null, "me", Duration.ZERO));
        assertTrue(unknown.matches("me", null, "me", Duration.ZERO));
        assertTrue(new ProcessIdentity(42L, Instant.EPOCH).matches("me", null, "me", Duration.ZERO));
        assertFalse(unknown.matches(null, null, "me", Duration.ZERO));
        assertFalse(unknown.matches("me", started, "me", Duration.ZERO));
    }

    // TODO-CASE A process that has ended has no identity and is not running.
    @Test
    void anEndedProcessHasNoIdentity() {
        FakeChild.Handle ended = new FakeChild.Handle(900_000_500, Instant.parse("2026-01-01T00:00:00Z"));
        ended.finish();

        assertEquals(Optional.empty(), ProcessIdentity.of(ended));
        assertEquals(Optional.empty(), new ProcessIdentity(900_000_500, null).running(null, Duration.ZERO));
    }
}
