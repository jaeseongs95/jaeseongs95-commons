// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToLongFunction;

import org.jspecify.annotations.Nullable;

/**
 * Cuts the values of an {@code IN} list into chunks, so that a statement stays below the number of parameters a database takes (each product has its own) and its text stays
 * short. Every value is read once, in the order it came in, and the results of a query run once per chunk are merged here.
 */
public final class InLists {
    /** At most 500 values in one list and 2000 list parameters in one statement. */
    public static final InLists DEFAULT = new InLists(500, 2000);

    private final int chunkSize;
    private final int maxParameters;

    /**
     * Creates the limits of one statement.
     *
     * @param chunkSize the most values of one {@code IN} list
     * @param maxParameters the most list parameters one statement binds, however often it names the list
     * @throws IllegalArgumentException if either is less than 1
     */
    public InLists(int chunkSize, int maxParameters) {
        if (chunkSize < 1 || maxParameters < 1) {
            throw new IllegalArgumentException("chunkSize and maxParameters must be at least 1: " + chunkSize + ", " + maxParameters);
        }
        this.chunkSize = chunkSize;
        this.maxParameters = maxParameters;
    }

    /**
     * The distinct values in the order they came in, cut into lists of at most the chunk size.
     *
     * @param <T> the type of a value
     * @param values the values, or {@code null} for none
     * @return the chunks; empty when there are no values
     */
    public <T> List<List<T>> chunks(@Nullable Collection<T> values) {
        return chunks(values, 1);
    }

    /**
     * The distinct values cut for a statement that binds the same list {@code occurrences} times: within the chunk size and, all occurrences together, within the most
     * parameters of a statement (a chunk holds at least one value).
     *
     * @param <T> the type of a value
     * @param values the values, or {@code null} for none
     * @param occurrences how often one statement names the list
     * @return the chunks; empty when there are no values
     * @throws IllegalArgumentException if {@code occurrences} is less than 1
     */
    public <T> List<List<T>> chunks(@Nullable Collection<T> values, int occurrences) {
        if (occurrences < 1) {
            throw new IllegalArgumentException("occurrences must be at least 1: " + occurrences);
        }
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        int limit = Math.clamp(maxParameters / occurrences, 1, chunkSize);
        List<T> distinct = new ArrayList<>(new LinkedHashSet<>(values));
        List<List<T>> out = new ArrayList<>();
        for (int start = 0; start < distinct.size(); start += limit) {
            out.add(distinct.subList(start, Math.min(start + limit, distinct.size())));
        }
        return out;
    }

    /**
     * The rows of {@code query} run once per chunk of the distinct {@code values}, chunk after chunk.
     *
     * @param <I> the type of a value
     * @param <R> the type of a row
     * @param values the values of the list
     * @param query the query of one chunk
     * @return the rows of all chunks
     */
    public <I, R> List<R> read(Collection<I> values, Function<List<I>, List<R>> query) {
        List<R> out = new ArrayList<>();
        for (List<I> chunk : chunks(values)) {
            out.addAll(query.apply(chunk));
        }
        return out;
    }

    /**
     * The first {@code limit} rows, in {@code order}, of a query run once per chunk, where each run gives its own first rows in that order. One chunk is returned as its query
     * gave it.
     *
     * @param <C> the type of a chunk
     * @param <R> the type of a row
     * @param chunks the chunks
     * @param query the query of one chunk
     * @param order the order of the query
     * @param limit the most rows
     * @return the first rows of all chunks
     */
    public <C, R> List<R> firstRows(List<C> chunks, Function<C, List<R>> query, Comparator<? super R> order, int limit) {
        if (chunks.size() == 1) {
            return query.apply(chunks.getFirst());
        }
        List<R> merged = new ArrayList<>();
        for (C chunk : chunks) {
            merged.addAll(query.apply(chunk));
        }
        merged.sort(order);
        return merged.size() > limit ? List.copyOf(merged.subList(0, limit)) : merged;
    }

    /**
     * As {@link #firstRows(List, Function, Comparator, int)}, for a query whose chunks can give the same row twice: the first row of each {@code key} is kept.
     *
     * @param <C> the type of a chunk
     * @param <R> the type of a row
     * @param <K> the type of a row's identity
     * @param chunks the chunks
     * @param query the query of one chunk
     * @param key the identity of a row
     * @param order the order of the query
     * @param limit the most rows
     * @return the first rows of all chunks, each key once
     */
    public <C, R, K> List<R> firstRows(List<C> chunks, Function<C, List<R>> query, Function<R, K> key, Comparator<? super R> order, int limit) {
        if (chunks.size() == 1) {
            return query.apply(chunks.getFirst());
        }
        Map<K, R> merged = new LinkedHashMap<>();
        for (C chunk : chunks) {
            for (R row : query.apply(chunk)) {
                merged.putIfAbsent(key.apply(row), row);
            }
        }
        List<R> sorted = new ArrayList<>(merged.values());
        sorted.sort(order);
        return sorted.size() > limit ? List.copyOf(sorted.subList(0, limit)) : sorted;
    }

    /**
     * The sum of a count run once per chunk.
     *
     * @param <C> the type of a chunk
     * @param chunks the chunks
     * @param count the count of one chunk
     * @return the sum
     */
    public <C> long sum(List<C> chunks, ToLongFunction<C> count) {
        long total = 0L;
        for (C chunk : chunks) {
            total += count.applyAsLong(chunk);
        }
        return total;
    }
}
