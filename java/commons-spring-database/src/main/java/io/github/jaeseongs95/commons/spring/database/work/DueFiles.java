// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import lombok.extern.slf4j.Slf4j;

/**
 * Deletes the stored files of items whose time has come, and files that no row names. An item is purged in three steps: first it is fenced, so that no file is added to it from then
 * on; then its files are deleted, outside any transaction; last its rows go. A run that stops halfway leaves an item that is due again. An item one of whose files cannot be
 * deleted is deferred: it stays due and moves behind the items that were due before this run, so that a number of stuck items does not keep the others from ever being reached.
 *
 * <p>A file whose row was never committed (the server stopped between writing the file and recording it) is found by its age: a file older than the given age that no row names is
 * deleted. A file that was found to have a row is remembered and not asked about again, which holds when a row goes only after its file.
 *
 * @param <I> an item that has files
 */
@Slf4j
public final class DueFiles<I> {
    /**
     * The rows of the application. Each method is a transaction of its own.
     *
     * @param <I> an item that has files
     */
    public interface Items<I> {
        /**
         * The items due at {@code now}, the one due longest first, at most {@code batch}.
         *
         * @param now the time of the run
         * @param batch the most to answer
         * @return the items
         */
        List<I> due(Instant now, int batch);

        /**
         * Closes an item that is still due at {@code now} to further files.
         *
         * @param item the item
         * @param now the time of the run
         * @return {@code false} when it is not due any more and keeps its files
         */
        boolean fence(I item, Instant now);

        /**
         * The files of a fenced item.
         *
         * @param item the item
         * @return their names in the storage
         */
        List<String> files(I item);

        /**
         * Removes the file rows of an item whose files are deleted.
         *
         * @param item the item
         */
        void purge(I item);

        /**
         * Moves the time of an item whose files could not all be deleted to {@code now}: it stays due, behind those due earlier.
         *
         * @param item the item
         * @param now the time of the run
         */
        void defer(I item, Instant now);

        /**
         * The names that no row has.
         *
         * @param names names of stored files
         * @return those among them without a row
         */
        List<String> unrecorded(List<String> names);
    }

    /** Where the files are. */
    public interface Storage {
        /**
         * Every stored file.
         *
         * @return the files
         */
        List<StoredFile> list();

        /**
         * Deletes a file; a file that is gone already is deleted.
         *
         * @param name its name
         * @throws RuntimeException when it cannot be deleted
         */
        void remove(String name);
    }

    /**
     * A stored file.
     *
     * @param name its name, as the rows have it
     * @param lastModified when it was last written
     */
    public record StoredFile(String name, Instant lastModified) {
    }

    private final Items<I> items;
    private final Storage storage;
    private final Duration orphanAge;
    private final int batch;
    private final Clock clock;
    /** The files that a row was found to name. */
    private final Set<String> recorded = ConcurrentHashMap.newKeySet();

    /**
     * Creates the procedure.
     *
     * @param items the rows
     * @param storage the files
     * @param orphanAge how old a file without a row has to be before it is deleted; longer than a write may take between its file and its row
     * @param batch the most items of one run; the next run takes the rest
     * @param clock the time, ticking in the precision in which the rows keep it
     * @throws IllegalArgumentException if the age or the batch is not positive
     */
    public DueFiles(Items<I> items, Storage storage, Duration orphanAge, int batch, Clock clock) {
        if (!orphanAge.isPositive() || batch < 1) {
            throw new IllegalArgumentException("The age of an orphan and the batch are positive: " + orphanAge + ", " + batch);
        }
        this.items = Objects.requireNonNull(items, "items");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.orphanAge = orphanAge;
        this.batch = batch;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Purges the items that are due and deletes the old files without a row.
     *
     * @return how many items were purged
     */
    public int reap() {
        Instant now = clock.instant();
        int purged = 0;
        for (I item : items.due(now, batch)) {
            if (!items.fence(item, now)) {
                continue;
            }
            if (removeAll(items.files(item))) {
                items.purge(item);
                purged++;
            } else {
                items.defer(item, now);
            }
        }
        sweep(now);
        return purged;
    }

    /** Deletes every one of the files that can be deleted; false when one of them could not. */
    private boolean removeAll(List<String> names) {
        boolean all = true;
        for (String name : names) {
            try {
                storage.remove(name);
            } catch (RuntimeException notRemoved) {
                LOG.warn("the stored file {} was not deleted; a later run tries again", name, notRemoved);
                all = false;
            }
        }
        return all;
    }

    private void sweep(Instant now) {
        Instant before = now.minus(orphanAge);
        List<String> old = storage.list().stream().filter(file -> file.lastModified().isBefore(before)).map(StoredFile::name).toList();
        recorded.retainAll(new HashSet<>(old));
        List<String> unknown = old.stream().filter(name -> !recorded.contains(name)).toList();
        if (unknown.isEmpty()) {
            return;
        }
        List<String> orphans = items.unrecorded(unknown);
        Set<String> found = new HashSet<>(unknown);
        orphans.forEach(found::remove);
        recorded.addAll(found);
        removeAll(orphans);
    }
}
