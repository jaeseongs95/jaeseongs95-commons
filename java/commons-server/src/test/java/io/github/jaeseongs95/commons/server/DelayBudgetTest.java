// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.Parallel;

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

    @Test
    @VeridgerCase("CF-TC-UNIT-0120")
    void theBudgetDelaysAndNeverRefuses() {
        assertThat(admitted(budget(), 6)).containsExactly(Duration.ZERO, Duration.ZERO, Duration.ZERO, DELAY, DELAY, DELAY);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0121")
    void theWindow() {
        DelayBudget budget = budget();
        admitted(budget, 4);

        nanos.addAndGet(59 * SECOND);
        assertThat(budget.admit().delay()).isEqualTo(DELAY);
        nanos.addAndGet(2 * SECOND);
        assertThat(admitted(budget, 4)).containsExactly(Duration.ZERO, Duration.ZERO, Duration.ZERO, DELAY);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0122")
    void aSuccessGivesItsCountBackOnce() {
        DelayBudget budget = budget();
        admitted(budget, 2);
        DelayBudget.Admission third = budget.admit();

        third.succeeded();
        third.succeeded();

        assertThat(budget.admit().delay()).as("the count that was given back is used again").isEqualTo(Duration.ZERO);
        assertThat(budget.admit().delay()).isEqualTo(DELAY);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0123")
    void aSuccessOfAnEarlierWindowChangesNothing() {
        DelayBudget budget = budget();
        DelayBudget.Admission old = budget.admit();
        nanos.addAndGet(61 * SECOND);
        admitted(budget, 3);

        old.succeeded();

        assertThat(budget.admit().delay()).isEqualTo(DELAY);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0124")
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

    // TODO-CASE A window whose checks were all given back ends: the next check starts a new one, so no twice the budget passes around the old end.
    @Test
    void aWindowWithNothingCountedIsOver() {
        DelayBudget budget = budget();
        budget.admit().succeeded();

        nanos.addAndGet(59 * SECOND);
        assertThat(admitted(budget, 3)).containsOnly(Duration.ZERO);
        nanos.addAndGet(2 * SECOND);
        assertThat(budget.admit().delay()).as("the window began at 59 s").isEqualTo(DELAY);
    }

    // TODO-CASE Checks that run together cannot overshoot the budget: exactly the allowed number is not delayed.
    @Test
    void checksThatRunTogetherDoNotOvershootTheBudget() throws InterruptedException {
        int threads = 16;
        int each = 2_000;
        int allowed = threads * each / 2;
        DelayBudget budget = new DelayBudget(nanos::get, allowed, WINDOW, DELAY);
        Callable<Integer> admissions = () -> {
            int atOnce = 0;
            for (int i = 0; i < each; i++) {
                if (budget.admit().delay().isZero()) {
                    atOnce++;
                }
            }
            return atOnce;
        };

        List<Integer> atOnce = Parallel.values(Parallel.all(Collections.nCopies(threads, admissions), Duration.ofSeconds(60)));

        assertThat(atOnce.stream().mapToInt(Integer::intValue).sum()).isEqualTo(allowed);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0125")
    void invalidArgumentsAreRefused() {
        assertThatThrownBy(() -> new DelayBudget(nanos::get, 0, WINDOW, DELAY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DelayBudget(nanos::get, 1, Duration.ZERO, DELAY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DelayBudget(nanos::get, 1, WINDOW, Duration.ofMillis(-1))).isInstanceOf(IllegalArgumentException.class);
    }
}
