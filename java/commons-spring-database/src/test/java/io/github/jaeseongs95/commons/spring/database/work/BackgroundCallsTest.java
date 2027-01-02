// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.Serial;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** {@link BackgroundCalls} over stored calls in memory. */
@VeridgerKind("UNIT")
class BackgroundCallsTest {
    /** A failure that may pass. */
    private static final class Unreachable extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;
    }

    /** A refusal of the application. */
    private static final class Denied extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;
    }

    /** The calls that wait, and everything that was done with them. */
    private static final class Stored implements BackgroundCalls.Calls<String> {
        private final Set<String> waiting = new LinkedHashSet<>();
        private final List<String> events = new ArrayList<>();
        private Supplier<String> work = () -> "answer";
        private Supplier<Boolean> keeping = () -> true;

        @Override
        public Optional<BackgroundCalls.Work> begin(String key) {
            return waiting.remove(key) ? Optional.of(() -> work.get()) : Optional.empty();
        }

        @Override
        public void done(String key, String answer) {
            if (keeping.get()) {
                events.add("done " + key + " " + answer);
            }
        }

        @Override
        public boolean refused(String key, Throwable failure) {
            events.add("refused " + key + " " + failure.getClass().getSimpleName());
            return failure instanceof Denied;
        }

        @Override
        public void retry(String key) {
            events.add("retry " + key);
            waiting.add(key);
        }

        @Override
        public void stillRunning(String key) {
            events.add("running " + key);
        }

        @Override
        public List<String> left(int held) {
            return waiting.stream().limit(1L + held).toList();
        }

        @Override
        public int purge() {
            return 3;
        }
    }

    private final Stored stored = new Stored();
    private final BackgroundCalls<String> calls = new BackgroundCalls<>(stored, Unreachable.class::isInstance);

    private static Supplier<String> failing(RuntimeException failure) {
        return () -> {
            throw failure;
        };
    }

    // TODO-CASE a failure that may pass puts the call back to wait without a refusal, and the next attempt ends it with its answer
    @Test
    void aFailureThatMayPassIsNoAnswer() {
        stored.waiting.add("a");
        stored.work = failing(new Unreachable());

        calls.handTo(Runnable::run, "a");

        assertEquals(List.of("retry a"), stored.events);
        assertEquals(List.of("a"), calls.left());
        stored.work = () -> "answer";
        calls.carryOut("a");
        assertEquals(List.of("retry a", "done a answer"), stored.events);
    }

    // TODO-CASE a failure that may pass while the answer is kept puts the call back to wait as well
    @Test
    void anAnswerThatCouldNotBeKeptIsTriedAgain() {
        stored.waiting.add("a");
        stored.keeping = () -> {
            throw new Unreachable();
        };

        calls.carryOut("a");

        assertEquals(List.of("retry a"), stored.events);
    }

    // TODO-CASE a refusal of the application ends the call quietly, and a call that is over is not carried out again
    @Test
    void aRefusalEndsTheCall() {
        stored.waiting.add("a");
        stored.work = failing(new Denied());

        calls.carryOut("a");
        calls.carryOut("a");

        assertEquals(List.of("refused a Denied"), stored.events);
    }

    // TODO-CASE a defect or an Error of the work ends the call and goes on to the thread, and the call can be handed again
    @Test
    void aDefectEndsTheCallAndGoesOn() {
        stored.waiting.add("a");
        IllegalStateException defect = new IllegalStateException("the disk went away");
        stored.work = failing(defect);

        assertSame(defect, assertThrows(IllegalStateException.class, () -> calls.handTo(Runnable::run, "a")));
        List<Runnable> threads = new ArrayList<>();
        calls.handTo(threads::add, "a");
        assertEquals(1, threads.size());

        stored.waiting.add("b");
        stored.work = () -> {
            throw new StackOverflowError("too deep");
        };
        assertThrows(StackOverflowError.class, () -> calls.carryOut("b"));
        assertEquals(List.of("refused a IllegalStateException", "refused b StackOverflowError"), stored.events);
    }

    // TODO-CASE a call that waits for a thread is handed once and not found as left until the thread ended it, and one that no thread takes is given back
    @Test
    void aWaitingCallIsHandedOnce() {
        stored.waiting.add("a");
        List<Runnable> threads = new ArrayList<>();

        calls.handTo(threads::add, "a");
        calls.handTo(threads::add, "a");
        assertEquals(1, threads.size());
        assertEquals(List.of(), calls.left());
        threads.getFirst().run();
        stored.waiting.add("a");
        assertEquals(List.of("a"), calls.left());

        Executor full = _ -> {
            throw new RejectedExecutionException("full");
        };
        assertThrows(RejectedExecutionException.class, () -> calls.handTo(full, "a"));
        assertEquals(List.of("a"), calls.left());
    }

    // TODO-CASE the calls that the server holds are asked for on top of the number that is read, so later calls are found
    @Test
    void heldCallsDoNotKeepLaterOnesOut() {
        stored.waiting.add("held");
        stored.waiting.add("later");

        calls.handTo(_ -> {
        }, "held");

        assertEquals(List.of("later"), calls.left());
    }

    // TODO-CASE a call that is carried out is noted as running each time the left calls are looked for, and no longer once it is over
    @Test
    void aCallThatRunsIsNotedAsRunning() {
        stored.waiting.add("a");
        stored.work = () -> {
            calls.left();
            return "answer";
        };

        calls.carryOut("a");
        calls.left();

        assertEquals(List.of("running a", "done a answer"), stored.events);
        assertEquals(3, calls.purge());
    }
}
