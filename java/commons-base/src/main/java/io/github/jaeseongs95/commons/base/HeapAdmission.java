// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * The share of the heap that the calls in flight may take, so that a program never runs out of memory. A call takes its share from the length it declares, before a byte of its body
 * is read, and gives it back when it is answered. The share is the length times the expansion (the body, the decoded call, what is built from it and the answer), counted in
 * mebibytes. A call waits while the budget is taken by others, in the order the calls came.
 */
public final class HeapAdmission {

    private static final long UNIT = 1024L * 1024L;

    private final Semaphore shares;
    private final int total;
    private final int expansion;
    private final Duration longestWait;

    private HeapAdmission(int total, int expansion, Duration wait) {
        this.total = total;
        this.expansion = expansion;
        this.longestWait = wait;
        this.shares = new Semaphore(total, true);
    }

    /**
     * The budget of a program with this heap: three quarters of it.
     *
     * @param heapBytes the largest heap of the program
     * @param expansion the bytes of heap that one byte of a call may take while it is answered, at least 1
     * @param wait how long a call waits for its share while other calls hold the budget
     * @return the budget
     * @throws IllegalArgumentException when {@code expansion} is below 1
     */
    public static HeapAdmission ofHeap(long heapBytes, int expansion, Duration wait) {
        requireArguments(expansion, wait);
        // a heap of more mebibytes than an int counts would overflow the count of shares
        return new HeapAdmission(Math.clamp(heapBytes / 4 * 3 / UNIT, 1, Integer.MAX_VALUE), expansion, wait);
    }

    /**
     * The budget that the largest call takes alone: a program has to have room for that one, and all the calls in flight get no more than it.
     *
     * @param maxBytes the length of the largest call, at least 1
     * @param expansion the bytes of heap that one byte of a call may take while it is answered, at least 1
     * @param wait how long a call waits for its share while other calls hold the budget
     * @return the budget
     * @throws IllegalArgumentException when {@code maxBytes} or {@code expansion} is below 1
     * @throws ArithmeticException when the share of the largest call is more mebibytes than an int counts
     */
    public static HeapAdmission ofOneLargestCall(long maxBytes, int expansion, Duration wait) {
        requireArguments(expansion, wait);
        if (maxBytes < 1) {
            throw new IllegalArgumentException("maxBytes must be at least 1: " + maxBytes);
        }
        return new HeapAdmission(Math.toIntExact(needed(maxBytes, expansion)), expansion, wait);
    }

    private static void requireArguments(int expansion, Duration wait) {
        Objects.requireNonNull(wait, "wait");
        if (expansion < 1) {
            throw new IllegalArgumentException("expansion must be at least 1: " + expansion);
        }
    }

    private static long needed(long bytes, int expansion) {
        // a declared length that no heap holds stays large instead of overflowing into a small share
        return bytes > (Long.MAX_VALUE - UNIT) / expansion ? Long.MAX_VALUE / UNIT : (bytes * expansion + UNIT - 1) / UNIT;
    }

    /**
     * The whole budget.
     *
     * @return the number of shares, each a mebibyte
     */
    public int total() {
        return total;
    }

    /**
     * The share of a call.
     *
     * @param declaredBytes the length the call declares
     * @return the share, at least one and at most the whole budget
     */
    public int shareOf(long declaredBytes) {
        return Math.clamp(needed(Math.max(0, declaredBytes), expansion), 1, total);
    }

    /**
     * Takes a share, waiting for the calls that hold the budget.
     *
     * @param share what {@link #shareOf} gave
     * @return {@code false} when the budget stays taken for the whole wait or the thread is interrupted, which is then marked again
     */
    public boolean enter(int share) {
        try {
            return shares.tryAcquire(share, TimeUnit.NANOSECONDS.convert(longestWait), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Gives a share back.
     *
     * @param share what {@link #enter} took
     */
    public void leave(int share) {
        shares.release(share);
    }
}
