// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Compares stored files with what the rows of the application say about them. A file that nothing names, or that a newer one replaced, is moved to a quarantine once it has been so
 * for longer than a grace time; a quarantined file that is in use again (its row came back, as after a restore of the rows) is moved back. Nothing is deleted by {@link #run}; only
 * {@link #purgeQuarantine}, which a caller asks for, deletes, and never a file that is in use.
 *
 * <p>One run at a time per store: two runs would move the same files.
 *
 * @param <K> names a stored file
 */
public final class Reconciler<K> {
    /** Whether the rows use a stored file. */
    public enum State {
        /** A row uses it. */
        IN_USE,
        /** A row named it and another file has taken its place. */
        REPLACED,
        /** No row names it. */
        UNREFERENCED
    }

    /**
     * What the rows say about a file.
     *
     * @param state whether it is used
     * @param replacedAt when another file took its place; given for {@link State#REPLACED} and for nothing else
     */
    public record Use(State state, @Nullable Instant replacedAt) {
        /**
         * Checks that a time of replacement is given exactly for a replaced file.
         *
         * @throws IllegalArgumentException otherwise
         */
        public Use {
            Objects.requireNonNull(state, "state");
            if ((state == State.REPLACED) == (replacedAt == null)) {
                throw new IllegalArgumentException("A time of replacement belongs to a replaced file: " + state);
            }
        }

        /**
         * A file that a row uses.
         *
         * @return the use
         */
        public static Use inUse() {
            return new Use(State.IN_USE, null);
        }

        /**
         * A file that another one replaced.
         *
         * @param at when
         * @return the use
         */
        public static Use replaced(Instant at) {
            return new Use(State.REPLACED, Objects.requireNonNull(at, "at"));
        }

        /**
         * A file that no row names.
         *
         * @return the use
         */
        public static Use unreferenced() {
            return new Use(State.UNREFERENCED, null);
        }
    }

    /**
     * A stored file.
     *
     * @param <K> names a stored file
     * @param key its name
     * @param lastModified when it was last written
     */
    public record Stored<K>(K key, Instant lastModified) {
    }

    /**
     * The rows of the application.
     *
     * @param <K> names a stored file
     */
    @FunctionalInterface
    public interface Uses<K> {
        /**
         * What the rows say about the files, as they are now.
         *
         * @param keys the names of stored files, at least one
         * @return a use for every one of them
         */
        Map<K, Use> of(List<K> keys);
    }

    /**
     * One folder of stored files with its quarantine.
     *
     * @param <K> names a stored file
     */
    public interface Store<K> {
        /**
         * The files that are in their place.
         *
         * @return the files, without those in the quarantine
         * @throws IOException when they cannot be listed
         */
        List<Stored<K>> list() throws IOException;

        /**
         * The files in the quarantine.
         *
         * @return the files
         * @throws IOException when they cannot be listed
         */
        List<Stored<K>> listQuarantined() throws IOException;

        /**
         * Moves a file to the quarantine.
         *
         * @param key its name
         * @throws IOException when it cannot be moved
         */
        void quarantine(K key) throws IOException;

        /**
         * Moves a quarantined file back to its place.
         *
         * @param key its name
         * @throws IOException when it cannot be moved
         */
        void restore(K key) throws IOException;

        /**
         * Deletes a quarantined file.
         *
         * @param key its name
         * @return {@code true} when there was one
         * @throws IOException when it cannot be deleted
         */
        boolean deleteQuarantined(K key) throws IOException;
    }

    /**
     * What a run found, and did when it was told to move.
     *
     * @param restored the quarantined files that are in use again
     * @param orphansQuarantined the files without a row that are past the grace time
     * @param orphansWaiting the files without a row that are younger than that
     * @param replacedQuarantined the replaced files that are past the grace time
     * @param quarantined the files in the quarantine after the run
     */
    public record Report(int restored, int orphansQuarantined, int orphansWaiting, int replacedQuarantined, int quarantined) {
    }

    private final Uses<K> uses;
    private final Duration grace;
    private final Clock clock;

    /**
     * Creates the comparison.
     *
     * @param uses the rows
     * @param grace how long a file stays in its place after it was written without a row, or after it was replaced
     * @param clock the time
     * @throws IllegalArgumentException if the grace time is negative
     */
    public Reconciler(Uses<K> uses, Duration grace, Clock clock) {
        if (grace.isNegative()) {
            throw new IllegalArgumentException("The grace time is not negative: " + grace);
        }
        this.uses = Objects.requireNonNull(uses, "uses");
        this.grace = grace;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Compares the files of a store with the rows. The quarantine is looked at first, so that a file that is used again is back before the files in their place are looked at.
     *
     * @param store the files
     * @param move {@code false} to report what a run would do and move nothing
     * @return what was found
     * @throws IOException when a file cannot be listed or moved
     * @throws IllegalStateException if the rows gave no use for a file; that file is not moved
     */
    public Report run(Store<K> store, boolean move) throws IOException {
        Instant now = clock.instant();
        int restored = 0;
        int orphansQuarantined = 0;
        int orphansWaiting = 0;
        int replacedQuarantined = 0;
        List<Stored<K>> held = store.listQuarantined();
        Map<K, Use> heldUses = usesOf(held);
        for (Stored<K> file : held) {
            if (useOf(heldUses, file.key()).state() == State.IN_USE) {
                if (move) {
                    store.restore(file.key());
                }
                restored++;
            }
        }
        List<Stored<K>> active = store.list();
        Map<K, Use> activeUses = usesOf(active);
        for (Stored<K> file : active) {
            Use use = useOf(activeUses, file.key());
            if (use.state() == State.IN_USE) {
                continue;
            }
            boolean replaced = use.state() == State.REPLACED;
            Instant since = replaced ? Objects.requireNonNull(use.replacedAt()) : file.lastModified();
            if (now.isBefore(since.plus(grace))) {
                if (!replaced) {
                    orphansWaiting++;
                }
                continue;
            }
            if (move) {
                store.quarantine(file.key());
            }
            if (replaced) {
                replacedQuarantined++;
            } else {
                orphansQuarantined++;
            }
        }
        return new Report(restored, orphansQuarantined, orphansWaiting, replacedQuarantined, store.listQuarantined().size());
    }

    /**
     * Deletes the quarantined files that are not in use; each is asked about right before it is deleted. A file that is in use again stays, and a following {@link #run} moves it
     * back.
     *
     * @param store the files
     * @return how many files were deleted
     * @throws IOException when the quarantine cannot be listed or a file cannot be deleted
     * @throws IllegalStateException if the rows gave no use for a file; that file is not deleted
     */
    public int purgeQuarantine(Store<K> store) throws IOException {
        int deleted = 0;
        for (Stored<K> file : store.listQuarantined()) {
            if (useOf(uses.of(List.of(file.key())), file.key()).state() != State.IN_USE && store.deleteQuarantined(file.key())) {
                deleted++;
            }
        }
        return deleted;
    }

    private Map<K, Use> usesOf(List<Stored<K>> files) {
        return files.isEmpty() ? Map.of() : uses.of(files.stream().map(Stored::key).toList());
    }

    /** A file that the rows say nothing about is not taken for one without a row: that would move, and later delete, a file that is used. */
    private Use useOf(Map<K, Use> answered, K key) {
        Use use = answered.get(key);
        if (use == null) {
            throw new IllegalStateException("The rows gave no use for a stored file.");
        }
        return use;
    }
}
