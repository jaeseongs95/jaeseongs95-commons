// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** What the update counts of a JDBC batch say, where each statement of the batch is to change one row. */
public final class BatchCounts {
    private BatchCounts() {
    }

    /**
     * The items whose statement did not change its one row. A driver may run a statement of a batch without a count ({@link Statement#SUCCESS_NO_INFO}); only those items are
     * handed to {@code notStored}, which reads them again.
     *
     * @param <T> the type of an item
     * @param counts the update counts of the batch
     * @param items the items of the statements, in their order
     * @param notStored of the items without a count, those whose row is not the one written; not called when every item has a count
     * @return the missed items: first those the counts name, then those the read names
     * @throws IllegalArgumentException if there is not one count for each item
     */
    public static <T> List<T> missed(int[] counts, List<T> items, Function<List<T>, List<T>> notStored) {
        if (counts.length != items.size()) {
            throw new IllegalArgumentException("The batch answered " + counts.length + " counts for " + items.size() + " statements.");
        }
        List<T> missed = new ArrayList<>();
        List<T> uncounted = new ArrayList<>();
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == Statement.SUCCESS_NO_INFO) {
                uncounted.add(items.get(i));
            } else if (counts[i] != 1) {
                missed.add(items.get(i));
            }
        }
        if (!uncounted.isEmpty()) {
            missed.addAll(notStored.apply(uncounted));
        }
        return missed;
    }
}
