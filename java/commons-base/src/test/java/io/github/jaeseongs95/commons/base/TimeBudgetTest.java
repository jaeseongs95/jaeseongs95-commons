// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The budget of a call on a clock that moves only when the test moves it. */
@VeridgerKind("UNIT")
class TimeBudgetTest {
    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final long HALF_MILLI_NANOS = 500_000L;

    // TODO-CASE A budget has what is left of it at most the cap of a wait, is passed when spent, and no budget gives every wait its cap and never passes.
    @Test
    void aBudgetCutsEveryWait() {
        AtomicLong now = new AtomicLong(7);
        TimeBudget longOne = TimeBudget.after(Duration.ofMillis(60_000), now::get);
        assertEquals(5_000, longOne.remainingMillis(5_000), "the cap of the wait is less than what is left");
        assertEquals(60_000, longOne.remainingMillis(120_000), "what is left is less than the cap");
        assertFalse(longOne.passed());

        TimeBudget spent = TimeBudget.after(Duration.ZERO, now::get);
        assertEquals(0, spent.remainingMillis(5_000));
        assertTrue(spent.passed());

        TimeBudget shortly = TimeBudget.after(Duration.ofMillis(30), now::get);
        now.addAndGet(29 * NANOS_PER_MILLI);
        assertFalse(shortly.passed(), "1 ms is left");
        assertEquals(1, shortly.remainingMillis(5_000));
        now.addAndGet(31 * NANOS_PER_MILLI);
        assertTrue(shortly.passed());
        assertEquals(-30, shortly.remainingMillis(5_000));
        assertEquals(59_940, longOne.remainingMillis(120_000), "the long budget lost the same 60 ms");

        TimeBudget none = TimeBudget.none();
        assertEquals(5_000, none.remainingMillis(5_000));
        assertEquals(Long.MAX_VALUE, none.remainingMillis(Long.MAX_VALUE));
        assertFalse(none.passed());
    }

    // TODO-CASE A wait within a budget is the whole milliseconds left at most its cap, and says whether the budget cut it; a cap equal to what is left is not cut and no budget never cuts.
    @Test
    void aWaitSaysWhetherTheBudgetCutIt() {
        AtomicLong now = new AtomicLong(HALF_MILLI_NANOS);
        TimeBudget budget = TimeBudget.from(0L, Duration.ofMillis(150), now::get);

        TimeBudget.Wait cut = budget.waitUpTo(200);
        assertEquals(new TimeBudget.Wait(149, true), cut);
        now.addAndGet(cut.millis() * NANOS_PER_MILLI);
        assertFalse(budget.passed(), "half a millisecond is left after the whole wait");
        assertEquals(0, budget.remainingMillis(200));

        now.set(HALF_MILLI_NANOS);
        assertEquals(new TimeBudget.Wait(100, false), budget.waitUpTo(100));
        assertEquals(new TimeBudget.Wait(149, false), budget.waitUpTo(149), "a cap equal to what is left");

        now.set(151 * NANOS_PER_MILLI);
        assertTrue(budget.passed());
        assertTrue(budget.waitUpTo(200).cutByBudget());
        assertTrue(budget.waitUpTo(200).millis() < 0);

        assertEquals(new TimeBudget.Wait(5_000, false), TimeBudget.none().waitUpTo(5_000));
    }

    // TODO-CASE A duration past what the clock counts is cut to it instead of failing or wrapping, on a clock that wraps around too.
    @Test
    void aDurationPastTheRangeOfTheClockIsCut() {
        AtomicLong now = new AtomicLong(Long.MAX_VALUE - NANOS_PER_MILLI);
        TimeBudget endless = TimeBudget.after(Duration.ofSeconds(Long.MAX_VALUE), now::get);
        TimeBudget overspent = TimeBudget.after(Duration.ofSeconds(Long.MIN_VALUE), now::get);
        now.addAndGet(2 * NANOS_PER_MILLI);

        assertFalse(endless.passed());
        assertEquals(5_000, endless.remainingMillis(5_000));
        assertTrue(overspent.passed());
        assertTrue(overspent.remainingMillis(5_000) < 0);
    }
}
