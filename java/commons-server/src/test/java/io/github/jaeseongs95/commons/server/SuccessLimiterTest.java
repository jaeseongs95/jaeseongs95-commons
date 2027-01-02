// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.MutableClock;
import io.github.jaeseongs95.commons.test.Parallel;

/** Only a success uses up the limit of a key: on a ticker the test moves. */
@VeridgerKind("UNIT")
class SuccessLimiterTest {
    private static final Duration WINDOW = Duration.ofSeconds(60);
    /** Only a failure reaches it. */
    private static final Duration STUCK = Duration.ofSeconds(60);

    private final MutableClock time = new MutableClock(Instant.EPOCH);

    private SuccessLimiter limiter(int allowed, int maxKeys) {
        return new SuccessLimiter(time.ticker(), allowed, WINDOW, maxKeys);
    }

    private static SuccessLimiter.Granted granted(SuccessLimiter limiter, String key, String operation) {
        SuccessLimiter.Entry entry = limiter.enter(key, operation);
        assertThat(entry).isInstanceOf(SuccessLimiter.Granted.class);
        return (SuccessLimiter.Granted) entry;
    }

    private static void succeed(SuccessLimiter limiter, String key, String operation) {
        try (SuccessLimiter.Granted place = granted(limiter, key, operation)) {
            place.succeeded();
        }
    }

    private static void fail(SuccessLimiter limiter, String key, String operation) {
        try (SuccessLimiter.Granted place = granted(limiter, key, operation)) {
            assertThat(place).isNotNull();
        }
    }

    // TODO-CASE failed operations give their places back and only successes use up the limit of a key
    @Test
    void onlySuccessesUseUpTheLimit() {
        SuccessLimiter limiter = limiter(2, 4);
        for (int i = 0; i < 10; i++) {
            fail(limiter, "key", "failing" + i);
        }
        succeed(limiter, "key", "one");
        succeed(limiter, "key", "two");

        assertThat(limiter.enter("key", "three")).isEqualTo(new SuccessLimiter.Limited());
        succeed(limiter, "other", "one");
    }

    // TODO-CASE running operations count against the limit until they are closed
    @Test
    void runningOperationsHoldPlaces() {
        SuccessLimiter limiter = limiter(2, 4);
        SuccessLimiter.Granted one = granted(limiter, "key", "one");
        SuccessLimiter.Granted two = granted(limiter, "key", "two");

        assertThat(limiter.enter("key", "three")).isEqualTo(new SuccessLimiter.Limited());
        one.close();
        granted(limiter, "key", "three").close();
        two.close();
    }

    // TODO-CASE a success stops counting exactly one window after it was made
    @Test
    void aSuccessCountsForExactlyOneWindow() {
        SuccessLimiter limiter = limiter(1, 4);
        try (SuccessLimiter.Granted place = granted(limiter, "key", "one")) {
            time.advance(Duration.ofSeconds(5));
            place.succeeded();
        }

        time.advance(WINDOW.minusNanos(1));
        assertThat(limiter.enter("key", "two")).isEqualTo(new SuccessLimiter.Limited());
        time.advance(Duration.ofNanos(1));
        succeed(limiter, "key", "two");
    }

    // TODO-CASE one operation of a key holds one place however often it is presented, and another operation is still admitted
    @Test
    void copiesOfOneOperationHoldOnePlace() {
        SuccessLimiter limiter = limiter(2, 4);
        SuccessLimiter.Granted held = granted(limiter, "key", "same");
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.enter("key", "same")).isEqualTo(new SuccessLimiter.Duplicate());
        }
        succeed(limiter, "key", "other");
        held.close();
    }

    // TODO-CASE a settled place does not free or count the place a later call holds for the same operation
    @Test
    void aSettledPlaceDoesNotTouchTheNextHolder() {
        SuccessLimiter limiter = limiter(3, 4);
        SuccessLimiter.Granted first = granted(limiter, "key", "same");
        first.succeeded();
        SuccessLimiter.Granted second = granted(limiter, "key", "same");

        first.succeeded();
        first.close();

        assertThat(limiter.enter("key", "same")).isEqualTo(new SuccessLimiter.Duplicate());
        second.close();
        succeed(limiter, "key", "two");
        succeed(limiter, "key", "three");
        assertThat(limiter.enter("key", "four")).isEqualTo(new SuccessLimiter.Limited());
    }

    // TODO-CASE a full table refuses a new key and resets no window that is in use
    @Test
    void aFullTableResetsNoLiveWindow() {
        SuccessLimiter limiter = limiter(1, 3);
        succeed(limiter, "first", "one");
        succeed(limiter, "second", "one");
        succeed(limiter, "third", "one");

        assertThat(limiter.enter("late", "one")).isEqualTo(new SuccessLimiter.Limited());
        assertThat(limiter.enter("first", "two")).isEqualTo(new SuccessLimiter.Limited());
        assertThat(limiter.enter("third", "two")).isEqualTo(new SuccessLimiter.Limited());
    }

    // TODO-CASE a full table forgets the key whose last success is the oldest once its window is over
    @Test
    void aFullTableForgetsTheKeyThatSucceededLongestAgo() {
        SuccessLimiter limiter = limiter(2, 2);
        succeed(limiter, "first", "one");
        time.advance(Duration.ofSeconds(10));
        succeed(limiter, "second", "one");
        time.advance(Duration.ofSeconds(10));
        succeed(limiter, "first", "two");

        time.advance(Duration.ofSeconds(50));
        succeed(limiter, "late", "one");
        succeed(limiter, "first", "three");
        assertThat(limiter.enter("first", "four")).isEqualTo(new SuccessLimiter.Limited());
    }

    // TODO-CASE a full table keeps keys with running operations and finds an idle expired key behind them
    @Test
    void runningKeysAreKeptAndPassedOver() {
        SuccessLimiter limiter = limiter(1, 2);
        SuccessLimiter.Granted running = granted(limiter, "running", "one");
        succeed(limiter, "idle", "one");
        time.advance(WINDOW);

        succeed(limiter, "late", "one");

        assertThat(limiter.enter("running", "one")).isEqualTo(new SuccessLimiter.Duplicate());
        assertThat(limiter.enter("another", "one")).isEqualTo(new SuccessLimiter.Limited());
        running.close();
        succeed(limiter, "another", "one");
    }

    // TODO-CASE a key whose only operation failed leaves the table at once
    @Test
    void aFailedKeyLeavesTheTable() {
        SuccessLimiter limiter = limiter(1, 1);
        fail(limiter, "failing", "one");
        succeed(limiter, "next", "one");
    }

    // TODO-CASE of operations that enter together exactly the allowed number get a place
    @Test
    void operationsThatEnterTogetherDoNotOvershootTheLimit() throws InterruptedException {
        SuccessLimiter limiter = limiter(5, 4);
        List<Callable<SuccessLimiter.Entry>> entries = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            String operation = "operation" + i;
            entries.add(() -> limiter.enter("key", operation));
        }

        List<SuccessLimiter.@Nullable Entry> answers = Parallel.values(Parallel.all(entries, STUCK));

        assertThat(answers).filteredOn(SuccessLimiter.Granted.class::isInstance).hasSize(5);
        assertThat(answers).filteredOn(SuccessLimiter.Limited.class::isInstance).hasSize(27);
    }

    /** A time source whose first call says that it is reading and waits to be released. */
    private static LongSupplier heldAtFirstCall(CountDownLatch reading, CountDownLatch release) {
        AtomicBoolean first = new AtomicBoolean(true);
        return () -> {
            if (first.compareAndSet(true, false)) {
                reading.countDown();
                try {
                    assertThat(release.await(STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
            }
            return 0;
        };
    }

    // TODO-CASE the time of an entry is read in its turn, so a call that waits behind another does not use a time read before it
    @Test
    void theTimeIsReadInTurn() throws Exception {
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        LongSupplier held = heldAtFirstCall(reading, release);
        SuccessLimiter limiter = new SuccessLimiter(held, 2, WINDOW, 2);
        Thread one = Thread.ofPlatform().daemon().start(() -> limiter.enter("key", "one"));
        try {
            assertThat(reading.await(STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
            Thread two = Thread.ofPlatform().daemon().start(() -> limiter.enter("key", "two"));
            Awaiting.until(() -> two.getState() == Thread.State.BLOCKED, STUCK, "the second call waits for the first");
            release.countDown();
            assertThat(two.join(STUCK)).isTrue();
        } finally {
            release.countDown();
        }
        assertThat(one.join(STUCK)).isTrue();
        assertThat(limiter.enter("key", "three")).isEqualTo(new SuccessLimiter.Limited());
    }

    // TODO-CASE a number of successes or of keys below one and a window that is not positive are refused
    @Test
    void unusableSettingsAreRefused() {
        assertThatThrownBy(() -> limiter(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> limiter(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SuccessLimiter(time.ticker(), 1, Duration.ZERO, 1)).isInstanceOf(IllegalArgumentException.class);
        succeed(limiter(Integer.MAX_VALUE, 1), "key", "one");
    }
}
