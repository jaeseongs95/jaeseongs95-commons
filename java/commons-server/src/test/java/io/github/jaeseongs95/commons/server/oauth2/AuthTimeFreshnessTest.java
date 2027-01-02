// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class AuthTimeFreshnessTest {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00.500Z");
    private static final Instant STARTED = NOW.minusSeconds(10);
    private static final Duration SKEW = Duration.ofSeconds(60);
    private static final Duration MAX_AGE = Duration.ofMinutes(5);

    private static boolean fresh(@Nullable Instant authTime, @Nullable Instant prior) {
        return AuthTimeFreshness.isFresh(authTime, STARTED, prior, NOW, SKEW, MAX_AGE);
    }

    // TODO-CASE Without an earlier auth_time only one of the start second or later is new; a missing, future or too old one is not.
    @Test
    void withoutAPriorOneTheStartSecondIsTheFloor() {
        Instant startSecond = STARTED.truncatedTo(ChronoUnit.SECONDS);

        assertThat(fresh(startSecond, null)).isTrue();
        assertThat(fresh(startSecond.minusSeconds(1), null)).isFalse();
        assertThat(fresh(null, null)).isFalse();
        assertThat(fresh(NOW.plus(SKEW), null)).isTrue();
        assertThat(fresh(NOW.plus(SKEW).plusSeconds(1), null)).isFalse();
        assertThat(AuthTimeFreshness.isFresh(NOW.minus(MAX_AGE), NOW.minus(MAX_AGE), null, NOW, SKEW, MAX_AGE)).isTrue();
        assertThat(AuthTimeFreshness.isFresh(NOW.minus(MAX_AGE).minusSeconds(1), NOW.minus(MAX_AGE).minusSeconds(1), null, NOW, SKEW, MAX_AGE)).isFalse();
    }

    // TODO-CASE With an earlier auth_time the new one is after it and not before the start minus the skew.
    @Test
    void withAPriorOneItMustBeLater() {
        Instant prior = NOW.minusSeconds(120);
        Instant floor = STARTED.minus(SKEW);
        assertThat(fresh(floor, prior)).isTrue();
        assertThat(fresh(floor.minusSeconds(1), prior)).isFalse();
        assertThat(fresh(prior, prior)).isFalse();

        Instant priorNear = floor.plusSeconds(1);
        assertThat(fresh(priorNear, priorNear)).isFalse();
        assertThat(fresh(priorNear.plusSeconds(1), priorNear)).isTrue();
    }
}
