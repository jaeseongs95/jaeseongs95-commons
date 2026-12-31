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
 */
public final class Awaiting {
    private static final Duration BETWEEN_LOOKS = Duration.ofMillis(20);

    private Awaiting() {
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
        long deadline = System.nanoTime() + limit.toNanos();
        Optional<T> answer = ask(look, what);
        while (answer.isEmpty()) {
            if (System.nanoTime() - deadline >= 0) {
                throw new AssertionError("Timed out waiting for " + what);
            }
            Thread.sleep(BETWEEN_LOOKS);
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
