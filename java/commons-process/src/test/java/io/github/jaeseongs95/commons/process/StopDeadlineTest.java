// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The deadline of a stop. The time is the machine's own, so no expectation here is a moment: a deadline that has passed is one of no length, and one that has not is far off.
 *
 * <pre>
 * d1  not armed    no stop is going on: what is left is the whole deadline, and a wait is not limited (not even to the deadline)
 * d2  armed        what is left is at most the deadline, a wait is limited to what is left and one that is shorter is not made longer; once the deadline has passed nothing is left
 * d3  armed once   the first arm fixes the moment; a second one (the other component of the stop) does not move it
 * d4  reset        a new start clears it: the next stop has the whole deadline again
 * d5  not negative a negative deadline is refused
 * </pre>
 */
@VeridgerKind("UNIT")
class StopDeadlineTest {
    private static final Duration SHORT = Duration.ofMillis(30);

    @Test
    @VeridgerCase("CF-TC-UNIT-0901")
    void whileNoStopIsGoingOnTheWholeDeadlineIsLeftAndAWaitIsNotLimited() {
        StopDeadline deadline = new StopDeadline(SHORT);

        assertEquals(SHORT, deadline.remaining());
        assertEquals(Duration.ofMinutes(5), deadline.limit(Duration.ofMinutes(5)), "the waits of the programs that end on their own are not changed by it");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0902")
    void aWaitIsLimitedToWhatIsLeft() {
        StopDeadline deadline = new StopDeadline(Duration.ofMinutes(30));
        deadline.arm();

        assertTrue(deadline.remaining().compareTo(Duration.ofMinutes(30)) <= 0);
        assertTrue(deadline.limit(Duration.ofHours(1)).compareTo(Duration.ofMinutes(30)) <= 0, "a long wait is cut to what is left");
        assertEquals(Duration.ofSeconds(1), deadline.limit(Duration.ofSeconds(1)), "a short wait is not made longer");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0903")
    void nothingIsLeftOnceTheDeadlineHasPassed() {
        StopDeadline passed = new StopDeadline(Duration.ZERO);
        passed.arm();

        assertEquals(Duration.ZERO, passed.remaining());
        assertEquals(Duration.ZERO, passed.limit(Duration.ofMillis(1)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0904")
    void theFirstArmFixesTheMomentAndTheSecondOneDoesNotMoveIt() {
        StopDeadline deadline = new StopDeadline(Duration.ofHours(1));
        deadline.arm();
        Duration passed = Duration.ofMillis(5);
        while (deadline.remaining().compareTo(Duration.ofHours(1).minus(passed)) > 0) {
            Thread.onSpinWait();
        }

        deadline.arm(); // the component that stops second

        assertTrue(deadline.remaining().compareTo(Duration.ofHours(1).minus(passed)) <= 0, "what had passed stays passed: " + deadline.remaining());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0905")
    void aResetGivesTheNextStopADeadlineOfItsOwn() {
        StopDeadline deadline = new StopDeadline(Duration.ZERO);
        deadline.arm();
        assertEquals(Duration.ZERO, deadline.limit(Duration.ofMinutes(5)));

        deadline.reset();
        assertEquals(Duration.ofMinutes(5), deadline.limit(Duration.ofMinutes(5)), "no stop is going on");

        deadline.arm();
        assertEquals(Duration.ZERO, deadline.limit(Duration.ofMinutes(5)));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0906")
    void aNegativeOrNullDeadlineOrWaitIsRefused() {
        assertThrows(NullPointerException.class, () -> new StopDeadline(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> new StopDeadline(Duration.ofMillis(-1)));
        StopDeadline deadline = new StopDeadline(SHORT);
        assertThrows(NullPointerException.class, () -> deadline.limit(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> deadline.limit(Duration.ofMillis(-1)));
        assertEquals(Duration.ZERO, deadline.limit(Duration.ZERO));
        deadline.arm();
        assertEquals(Duration.ZERO, deadline.limit(Duration.ZERO));
    }
}
