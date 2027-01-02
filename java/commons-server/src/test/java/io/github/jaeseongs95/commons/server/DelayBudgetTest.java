// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The budget delays and never refuses: on a ticker the test moves. */
@VeridgerKind("UNIT")
class DelayBudgetTest {
    private static final Duration WINDOW = Duration.ofSeconds(60);
    private static final Duration DELAY = Duration.ofSeconds(2);
    private static final long SECOND = 1_000_000_000L;

    private final AtomicLong nanos = new AtomicLong();

    private DelayBudget budget() {
        return new DelayBudget(nanos::get, 3, WINDOW, DELAY);
    }

    private static List<Duration> admitted(DelayBudget budget, int times) {
        List<Duration> delays = new ArrayList<>();
        for (int i = 0; i < times; i++) {
            delays.add(budget.admit().delay());
        }
        return delays;
    }

    // TODO-CASE Checks inside the budget are not delayed, every one beyond it is, and none is refused.
    @Test
    void theBudgetDelaysAndNeverRefuses() {
        assertThat(admitted(budget(), 6)).containsExactly(Duration.ZERO, Duration.ZERO, Duration.ZERO, DELAY, DELAY, DELAY);
    }

    // TODO-CASE The window counts on the difference of the ticker: 59 s is still the window, 61 s starts a new one.
    @Test
    void theWindow() {
        DelayBudget budget = budget();
        admitted(budget, 4);

        nanos.addAndGet(59 * SECOND);
        assertThat(budget.admit().delay()).isEqualTo(DELAY);
        nanos.addAndGet(2 * SECOND);
        assertThat(admitted(budget, 4)).containsExactly(Duration.ZERO, Duration.ZERO, Duration.ZERO, DELAY);
    }

    // TODO-CASE A success gives its count back once, however often it is said.
    @Test
    void aSuccessGivesItsCountBackOnce() {
        DelayBudget budget = budget();
        admitted(budget, 2);
        DelayBudget.Admission third = budget.admit();

        third.succeeded();
        third.succeeded();

        assertThat(budget.admit().delay()).as("the count that was given back is used again").isEqualTo(Duration.ZERO);
        assertThat(budget.admit().delay()).isEqualTo(DELAY);
    }

    // TODO-CASE A success of a check counted in an earlier window takes no failure out of the new one.
    @Test
    void aSuccessOfAnEarlierWindowChangesNothing() {
        DelayBudget budget = budget();
        DelayBudget.Admission old = budget.admit();
        nanos.addAndGet(61 * SECOND);
        admitted(budget, 3);

        old.succeeded();

        assertThat(budget.admit().delay()).isEqualTo(DELAY);
    }

    // TODO-CASE A negative ticker, a window that ends exactly at 0 and a ticker that wraps around are windows like any other.
    @Test
    void negativeAndWrappingTickers() {
        for (long start : new long[] {-1_000 * SECOND, -60 * SECOND, Long.MAX_VALUE - 10 * SECOND}) {
            nanos.set(start);
            DelayBudget budget = budget();

            assertThat(admitted(budget, 4)).as("start " + start).containsExactly(Duration.ZERO, Duration.ZERO, Duration.ZERO, DELAY);
            nanos.addAndGet(30 * SECOND);
            assertThat(budget.admit().delay()).as("30 s later, start " + start).isEqualTo(DELAY);
            nanos.addAndGet(31 * SECOND);
            assertThat(budget.admit().delay()).as("61 s later, start " + start).isEqualTo(Duration.ZERO);
        }
    }

    // TODO-CASE A budget is not made with a value that would allow nothing or wait backwards.
    @Test
    void invalidArgumentsAreRefused() {
        assertThatThrownBy(() -> new DelayBudget(nanos::get, 0, WINDOW, DELAY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DelayBudget(nanos::get, 1, Duration.ZERO, DELAY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DelayBudget(nanos::get, 1, WINDOW, Duration.ofMillis(-1))).isInstanceOf(IllegalArgumentException.class);
    }
}
