// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Predicate;

import lombok.extern.slf4j.Slf4j;

/**
 * Calls that are carried out apart from the request that asks for them. A call is accepted and stored by the application, handed to a thread after the commit ({@link #handTo}),
 * and ends in an answer or a refusal; a call that a stopped server left is found with {@link #left}. A failure that may pass (a database that cannot be reached, a time limit) is
 * no end of a call: the call goes back to wait and is tried again, as often as {@link Calls#begin} allows. One object serves one server: it remembers which calls this server
 * holds. It opens no transaction.
 *
 * <p>Carrying a call out twice has to be harmless (a receipt under its key, work that goes on where it stopped), because a call that was cut off is begun again.
 *
 * @param <K> names a call; equal keys are the same call
 */
@Slf4j
public final class BackgroundCalls<K> {
    /**
     * The work of a call that was begun.
     */
    @FunctionalInterface
    public interface Work {
        /**
         * Does the work.
         *
         * @return the answer to keep
         * @throws RuntimeException when the work is refused or fails
         */
        String carryOut();
    }

    /**
     * The stored calls of the application. Each method is a transaction of its own.
     *
     * @param <K> names a call
     */
    public interface Calls<K> {
        /**
         * Marks a call that waits, or was cut off, as running. A store that limits the attempts ends a call that has used them up and answers empty.
         *
         * @param key the call
         * @return its work, or empty when somebody else carries it out or it is over
         */
        Optional<Work> begin(K key);

        /**
         * Keeps the answer of a running call, which is over now.
         *
         * @param key the call
         * @param answer what {@link Work#carryOut} answered
         */
        void done(K key, String answer);

        /**
         * Ends a running call that failed for good, keeping what its caller is to be told.
         *
         * @param key the call
         * @param failure why it failed
         * @return {@code true} when the failure is a refusal of the application; {@code false} for a defect, which then goes on to the thread that carried the call out
         */
        boolean refused(K key, Throwable failure);

        /**
         * Puts a running call back to wait, after a failure that may pass.
         *
         * @param key the call
         */
        void retry(K key);

        /**
         * Notes that a running call is still being carried out, so that nobody takes it for cut off.
         *
         * @param key the call
         */
        void stillRunning(K key);

        /**
         * The calls that nobody carries out, oldest first: as many as the store reads at once, and {@code held} more.
         *
         * @param held how many calls the asking server holds and will leave out
         * @return the calls
         */
        List<K> left(int held);

        /**
         * Deletes the calls that have been over for as long as the application keeps them.
         *
         * @return how many
         */
        int purge();
    }

    private final Calls<K> calls;
    private final Predicate<? super Throwable> transientFailure;
    /** The calls that threads of this server carry out now. */
    private final Set<K> carried = ConcurrentHashMap.newKeySet();
    /** The calls that this server handed to a thread and that have not ended there: each is handed once. */
    private final Set<K> handed = ConcurrentHashMap.newKeySet();

    /**
     * Creates the procedure over the stored calls.
     *
     * @param calls the stored calls
     * @param transientFailure whether a failure may pass when the call is tried again; every failure of the work, of {@link Calls#done} included, is asked about
     */
    public BackgroundCalls(Calls<K> calls, Predicate<? super Throwable> transientFailure) {
        this.calls = Objects.requireNonNull(calls, "calls");
        this.transientFailure = Objects.requireNonNull(transientFailure, "transientFailure");
    }

    /**
     * Hands the call to a thread of {@code executor}, which then carries it out. A call that waits for a thread already is not handed again until a thread has ended it.
     *
     * @param executor runs the work
     * @param key the call
     * @throws RejectedExecutionException when the executor refuses; the call is given back to the next {@link #left}
     */
    public void handTo(Executor executor, K key) {
        if (!handed.add(key)) {
            return;
        }
        try {
            executor.execute(() -> carryOut(key));
        } catch (RejectedExecutionException full) {
            handed.remove(key);
            throw full;
        }
    }

    /**
     * Does the work of the call and keeps its answer or its refusal; nothing when it is over or somebody else does it.
     *
     * @param key the call
     * @throws RuntimeException a failure that {@link Calls#refused} did not take for a refusal, or a failure of the store while ending the call
     */
    public void carryOut(K key) {
        try {
            Optional<Work> begun = calls.begin(key);
            if (begun.isPresent()) {
                run(key, begun.get());
            }
        } finally {
            handed.remove(key);
        }
    }

    private void run(K key, Work work) {
        carried.add(key);
        try {
            calls.done(key, work.carryOut());
        } catch (RuntimeException | Error failure) {
            if (transientFailure.test(failure)) {
                giveBack(key, failure);
            } else if (!refuse(key, failure)) {
                LOG.error("the call {} failed and is ended", key);
                throw failure;
            }
        } finally {
            carried.remove(key);
        }
    }

    private void giveBack(K key, Throwable failure) {
        try {
            calls.retry(key);
        } catch (RuntimeException | Error notGivenBack) {
            notGivenBack.addSuppressed(failure);
            throw notGivenBack;
        }
        LOG.warn("the call {} failed and waits to be tried again", key, failure);
    }

    private boolean refuse(K key, Throwable failure) {
        try {
            return calls.refused(key, failure);
        } catch (RuntimeException | Error notKept) {
            notKept.addSuppressed(failure);
            throw notKept;
        }
    }

    /**
     * The calls that nobody carries out, as after a stop of the server. The calls that this server carries out are noted as running first, so that work which takes long is not
     * begun a second time; the calls that it holds are left out and do not use up the number that is read.
     *
     * @return the calls to hand to a thread
     */
    public List<K> left() {
        carried.forEach(calls::stillRunning);
        Set<K> held = Set.copyOf(handed);
        return calls.left(held.size()).stream().filter(key -> !held.contains(key)).toList();
    }

    /**
     * Deletes the calls that have been over for long.
     *
     * @return how many
     */
    public int purge() {
        return calls.purge();
    }
}
