// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.FutureTask;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.Awaiting;

@VeridgerKind("UNIT")
class HeapAdmissionTest {

    private static final long MIB = 1024L * 1024L;
    private static final int EXPANSION = 8;
    private static final long LARGEST_CALL = 24 * MIB;

    // TODO-CASE The budget is three quarters of the heap in mebibytes, and a call takes its length times the expansion, at least one share and at most the budget.
    @Test
    void theShareOfACall() {
        HeapAdmission memory = HeapAdmission.ofHeap(512 * MIB, EXPANSION, Duration.ZERO);

        assertThat(memory.total()).isEqualTo(384);
        assertThat(memory.shareOf(0)).isEqualTo(1);
        assertThat(memory.shareOf(1000)).isEqualTo(1);
        assertThat(memory.shareOf(MIB)).isEqualTo(EXPANSION);
        assertThat(memory.shareOf(LARGEST_CALL)).isEqualTo(192);
        assertThat(HeapAdmission.ofHeap(64 * MIB, EXPANSION, Duration.ZERO).shareOf(LARGEST_CALL)).as("capped at a small budget").isEqualTo(48);
    }

    // TODO-CASE A declared length that would overflow the multiplication takes the whole budget and not a small share.
    @Test
    void aDeclaredLengthBeyondEveryHeapTakesTheWholeBudget() {
        HeapAdmission memory = HeapAdmission.ofHeap(512 * MIB, EXPANSION, Duration.ZERO);

        assertThat(memory.shareOf(Long.MAX_VALUE)).isEqualTo(memory.total());
        assertThat(memory.shareOf(-1)).isEqualTo(1);
    }

    // TODO-CASE The budget of one largest call is the share of that call, which takes all of it.
    @Test
    void theBudgetOfOneLargestCall() {
        HeapAdmission memory = HeapAdmission.ofOneLargestCall(LARGEST_CALL, EXPANSION, Duration.ZERO);

        assertThat(memory.shareOf(LARGEST_CALL)).isEqualTo(memory.total());
        assertThat(HeapAdmission.ofHeap(Long.MAX_VALUE, EXPANSION, Duration.ZERO).shareOf(LARGEST_CALL)).as("not cut").isEqualTo(memory.total());
        assertThatThrownBy(() -> HeapAdmission.ofOneLargestCall(0, EXPANSION, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HeapAdmission.ofHeap(MIB, 0, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE A heap of more mebibytes than an int counts is a budget of the most shares, never an overflowed count.
    @Test
    void aHeapBeyondTheCountIsTheLargestBudget() {
        assertThat(HeapAdmission.ofHeap(Long.MAX_VALUE, EXPANSION, Duration.ZERO).total()).isEqualTo(Integer.MAX_VALUE);
    }

    // TODO-CASE A call waits while others hold the budget and is admitted when they leave; past its wait it is not admitted.
    @Test
    void callsWaitForTheirShare() throws Exception {
        HeapAdmission hurried = HeapAdmission.ofHeap(4 * MIB, EXPANSION, Duration.ofMillis(1));
        assertThat(hurried.enter(hurried.total())).isTrue();
        assertThat(hurried.enter(1)).isFalse();

        HeapAdmission memory = HeapAdmission.ofHeap(4 * MIB, EXPANSION, Duration.ofSeconds(30));
        assertThat(memory.enter(memory.total())).isTrue();
        FutureTask<Boolean> waiting = new FutureTask<>(() -> memory.enter(1));
        Thread caller = Thread.ofVirtual().start(waiting);
        Awaiting.until(() -> caller.getState() == Thread.State.TIMED_WAITING, Duration.ofSeconds(30), "the call waits for its share");
        memory.leave(memory.total());
        assertThat(waiting.get()).isTrue();
    }
}
