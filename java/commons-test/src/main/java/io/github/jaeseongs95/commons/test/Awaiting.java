// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * Waits for what another process or the server does and gives no notice of: a file it writes, a state it reaches. The caller looks for it, sleeps a few
 * milliseconds and looks again, until the limit. What can be waited for itself (a latch, the end of a process) is waited for there and not here.
 *
 * <p>The first look comes at once; the pauses between looks start at 5 ms and double up to 100 ms, so a state that is reached early is seen early and one that takes long costs
 * few looks. {@link #answer}, {@link #until}, {@link #file} and {@link #textOf} fail the test when the limit passes; {@link #within} and {@link #holdsFor} answer with a boolean.
 */
public final class Awaiting {
    private static final long FIRST_PAUSE_MILLIS = 5;
    private static final long LONGEST_PAUSE_MILLIS = 100;

    private Awaiting() {
    }

    /**
     * A condition that a wait looks at; it may throw what the test may throw.
     *
     * @param <E> the exception a look may throw
     */
    @FunctionalInterface
    public interface Condition<E extends Exception> {
        /**
         * Looks once.
         *
         * @return whether the condition holds now
         * @throws E when the look fails
         */
        boolean holds() throws E;
    }

    /** The looks of one wait: the pauses between them, until its time is up. */
    private static final class Looks {
        private final long end;
        private long pause = FIRST_PAUSE_MILLIS;

        Looks(Duration time) {
            end = System.nanoTime() + time.toNanos();
        }

        /** Pauses until the next look is due; false, without a pause, once the time is up. */
        boolean another() throws InterruptedException {
            long left = end - System.nanoTime();
            if (left <= 0) {
                return false;
            }
            Thread.sleep(Math.clamp(left / 1_000_000, 1, pause));
            pause = Math.min(pause * 2, LONGEST_PAUSE_MILLIS);
            return true;
        }
    }

    /**
     * The first answer {@code look} gives. It is asked on the caller's thread, so that it sees what is bound to that thread, such as the connection of a transaction. A look that
     * fails ends the wait with its failure, and no answer within {@code limit} is an {@link AssertionError}.
     *
     * @param <T> the answer type
     * @param look probe invoked repeatedly until it returns a non-empty {@link Optional}
     * @param limit maximum time to wait before failing with {@link AssertionError}
     * @param what description of what is awaited, included in failure messages
     * @return the first present value returned by {@code look}
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    public static <T> T answer(Callable<Optional<T>> look, Duration limit, String what) throws InterruptedException {
        Looks looks = new Looks(limit);
        Optional<T> answer = ask(look, what);
        while (answer.isEmpty()) {
            if (!looks.another()) {
                throw new AssertionError("Timed out after " + limit.toMillis() + " ms waiting for " + what);
            }
            answer = ask(look, what);
        }
        return answer.get();
    }

    private static <T> Optional<T> ask(Callable<Optional<T>> look, String what) throws InterruptedException {
        try {
            return look.call();
        } catch (RuntimeException | InterruptedException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new AssertionError("Failed while waiting for " + what + ": " + failure, failure);
        }
    }

    /**
     * Returns once {@code condition} holds.
     *
     * @param condition probe returning {@code true} once the awaited state is reached
     * @param limit maximum time to wait before failing with {@link AssertionError}
     * @param what description of the awaited condition, included in failure messages
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    public static void until(Callable<Boolean> condition, Duration limit, String what) throws InterruptedException {
        answer(() -> condition.call() ? Optional.of(true) : Optional.empty(), limit, what);
    }

    /**
     * Looks at the condition until it holds or {@code limit} has passed, for a test that asserts on the answer itself. What the condition throws reaches the caller unchanged.
     *
     * @param <E> the exception a look may throw
     * @param condition probe returning {@code true} once the awaited state is reached
     * @param limit maximum time to wait
     * @return whether the condition held before the time was up (it is looked at once more at the end)
     * @throws E when a look fails
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    public static <E extends Exception> boolean within(Condition<E> condition, Duration limit) throws E, InterruptedException {
        Looks looks = new Looks(limit);
        do {
            if (condition.holds()) {
                return true;
            }
        } while (looks.another());
        return false;
    }

    /**
     * Looks at the condition during the whole of {@code duration} (at its start, between, and at its end).
     *
     * @param <E> the exception a look may throw
     * @param condition probe returning {@code true} while the state holds
     * @param duration how long the condition has to hold
     * @return whether it held at every look; {@code false} at the first look at which it did not
     * @throws E when a look fails
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    public static <E extends Exception> boolean holdsFor(Condition<E> condition, Duration duration) throws E, InterruptedException {
        Looks looks = new Looks(duration);
        do {
            if (!condition.holds()) {
                return false;
            }
        } while (looks.another());
        return true;
    }

    /**
     * Keeps the calling thread for {@code duration}, as a program that the test plays does when it is slow, does not answer, or runs until it is stopped: a stub of a child process,
     * a stand-in server. The test waits on the subject, not on this.
     *
     * @param duration how long to stay
     * @throws InterruptedException if the thread is interrupted
     */
    public static void hang(Duration duration) throws InterruptedException {
        Thread.sleep(duration);
    }

    /**
     * Returns once {@code file} is there.
     *
     * @param file path whose existence is awaited
     * @param limit maximum time to wait before failing with {@link AssertionError}
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    public static void file(Path file, Duration limit) throws InterruptedException {
        until(() -> Files.exists(file), limit, "the file " + file);
    }

    /**
     * The text of {@code file}, stripped, once the file is there and has one.
     *
     * @param file path whose non-blank text is awaited
     * @param limit maximum time to wait before failing with {@link AssertionError}
     * @return the stripped non-empty text read from {@code file}
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    public static String textOf(Path file, Duration limit) throws InterruptedException {
        return answer(() -> Files.exists(file) ? Optional.of(Files.readString(file).strip()).filter(text -> !text.isEmpty()) : Optional.empty(), limit, "a text in " + file);
    }
}
