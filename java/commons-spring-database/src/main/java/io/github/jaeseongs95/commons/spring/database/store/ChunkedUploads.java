// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.InLists;
import io.github.jaeseongs95.commons.database.Statements;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;

/**
 * The rows of uploads that come in numbered chunks: each change is one conditional {@code UPDATE} on the state, and for a chunk also on the number of chunks taken, so a
 * chunk is counted once and a finished or expired upload is not changed. The application owns the table and inserts and reads its rows; the names are checked when the object
 * is made and every value is bound. A statement joins the caller's transaction and fails with Spring's exceptions.
 */
public final class ChunkedUploads {
    /**
     * The table of the uploads.
     *
     * @param name the table, with or without its schema
     * @param id the id of an upload
     * @param bundle what uploads that belong together share
     * @param state the state, a text
     * @param nextSequence the number of chunks taken, which is the number of the next one
     * @param storedBytes the bytes stored
     * @param receivedBytes the bytes received
     * @param lastChunkSha256 the digest of the last chunk, null before one
     * @param storageKey where the bytes are
     * @param declaredSize the size the sender declared
     * @param expires the expiry of an open upload
     * @param updated when the row was last written
     */
    public record Table(@Untainted String name, @Untainted String id, @Untainted String bundle, @Untainted String state, @Untainted String nextSequence,
            @Untainted String storedBytes, @Untainted String receivedBytes, @Untainted String lastChunkSha256, @Untainted String storageKey, @Untainted String declaredSize,
            @Untainted String expires, @Untainted String updated) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Table {
            Statements.requireTable(name);
            List.of(id, bundle, state, nextSequence, storedBytes, receivedBytes, lastChunkSha256, storageKey, declaredSize, expires, updated)
                    .forEach(Statements::requireColumn);
        }
    }

    /**
     * The values of the state column.
     *
     * @param open an upload that takes chunks
     * @param completed a finished upload
     */
    public record States(String open, String completed) {
        /** Both are given. */
        public States {
            Objects.requireNonNull(open, "open");
            Objects.requireNonNull(completed, "completed");
        }
    }

    private final JdbcClient jdbc;
    private final ConnectedDialect dialect;
    private final UtcTimestampColumns columns;
    private final Table table;
    private final States states;

    /**
     * Creates the statements of one table.
     *
     * @param jdbc the client of the application's store
     * @param dialect the dialect of its database
     * @param columns the conversion of its timestamp columns
     * @param table the table
     * @param states the values of its state column
     */
    public ChunkedUploads(JdbcClient jdbc, ConnectedDialect dialect, UtcTimestampColumns columns, Table table, States states) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.columns = Objects.requireNonNull(columns, "columns");
        this.table = Objects.requireNonNull(table, "table");
        this.states = Objects.requireNonNull(states, "states");
    }

    /**
     * Records the chunk with the number {@code expectedSequence} of an open upload that has not expired at {@code now}.
     *
     * @param id the upload
     * @param expectedSequence the number of the chunk
     * @param storedBytes the bytes stored with it
     * @param receivedBytes the bytes received with it
     * @param chunkSha256 its digest
     * @param expiresAt the new expiry
     * @param now the time of the call
     * @return {@code false} when the upload is not open, has expired or does not expect this chunk
     */
    public boolean advance(String id, long expectedSequence, long storedBytes, long receivedBytes, String chunkSha256, Instant expiresAt, Instant now) {
        LocalDateTime time = columns.column(now);
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.storedBytes() + " = ?, " + table.receivedBytes() + " = ?, " + table.nextSequence() + " = ?, "
                + table.lastChunkSha256() + " = ?, " + table.expires() + " = ?, " + table.updated() + " = ? WHERE " + table.id() + " = ? AND " + table.state()
                + " = ? AND " + table.nextSequence() + " = ? AND " + table.expires() + " > ?")
                .params(storedBytes, receivedBytes, expectedSequence + 1, chunkSha256, columns.column(expiresAt), time, id, states.open(), expectedSequence, time)
                .update() == 1;
    }

    /**
     * Forgets the chunks of an open upload and gives it the storage key of a new file, when it has taken {@code expectedSequence} chunks.
     *
     * @param id the upload
     * @param expectedSequence the chunks it has taken
     * @param newStorageKey where the new bytes go
     * @param now the time of the call
     * @return {@code false} when the upload is not open or has another number of chunks
     */
    public boolean restart(String id, long expectedSequence, String newStorageKey, Instant now) {
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.storageKey() + " = ?, " + table.storedBytes() + " = 0, " + table.receivedBytes() + " = 0, "
                + table.nextSequence() + " = 0, " + table.lastChunkSha256() + " = NULL, " + table.updated() + " = ? WHERE " + table.id() + " = ? AND " + table.state()
                + " = ? AND " + table.nextSequence() + " = ?")
                .params(newStorageKey, columns.column(now), id, states.open(), expectedSequence).update() == 1;
    }

    /**
     * Records, once, that the empty file of an open upload of declared size 0 was sent: it has no chunk, so its last chunk digest is set to that of no bytes.
     *
     * @param id the upload
     * @param emptySha256 the digest of no bytes
     * @param now the time of the call
     * @return {@code false} when it was recorded before, or the upload is not open, has expired or declares bytes
     */
    public boolean takeEmpty(String id, String emptySha256, Instant now) {
        LocalDateTime time = columns.column(now);
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.lastChunkSha256() + " = ?, " + table.updated() + " = ? WHERE " + table.id() + " = ? AND "
                + table.state() + " = ? AND " + table.declaredSize() + " = 0 AND " + table.nextSequence() + " = 0 AND " + table.lastChunkSha256() + " IS NULL AND "
                + table.expires() + " > ?")
                .params(emptySha256, time, id, states.open(), time).update() == 1;
    }

    /**
     * Moves the expiry of every open upload of a bundle, so none expires before the others finish.
     *
     * @param bundleId the bundle
     * @param expiresAt the new expiry
     * @param now the time of the call
     * @return the number of uploads changed
     */
    public int extendBundle(String bundleId, Instant expiresAt, Instant now) {
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.expires() + " = ?, " + table.updated() + " = ? WHERE " + table.bundle() + " = ? AND " + table.state()
                + " = ?")
                .params(columns.column(expiresAt), columns.column(now), bundleId, states.open()).update();
    }

    /**
     * Finishes an open upload.
     *
     * @param id the upload
     * @param storedBytes the bytes stored in the end
     * @param now the time of the call
     * @return {@code false} when the upload is not open
     */
    public boolean complete(String id, long storedBytes, Instant now) {
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.state() + " = ?, " + table.storedBytes() + " = ?, " + table.updated() + " = ? WHERE " + table.id()
                + " = ? AND " + table.state() + " = ?")
                .params(states.completed(), storedBytes, columns.column(now), id, states.open()).update() == 1;
    }

    /**
     * The open uploads that have expired at {@code now}, the earliest expiry first.
     *
     * @param <R> type of a row
     * @param columns the columns to read
     * @param mapper makes a row of them
     * @param now the time of the call
     * @param limit the most rows; none when it is 0 or less
     * @return the rows
     * @throws IllegalArgumentException if no column, or no column name, is given
     */
    public <R> List<R> expired(List<@Untainted String> columns, RowMapper<R> mapper, Instant now, int limit) {
        String select = "SELECT " + StoreSql.columnList(columns) + " FROM " + table.name() + " WHERE " + table.state() + " = ? AND " + table.expires() + " <= ? ORDER BY "
                + table.expires() + " ASC, " + table.id() + " ASC";
        if (limit <= 0) {
            return List.of();
        }
        return jdbc.sql(dialect.applyLimit(select, "?")).params(states.open(), this.columns.column(now), limit).query(mapper).list();
    }

    /**
     * Deletes an upload that is open and has expired at {@code now}.
     *
     * @param id the upload
     * @param now the time of the call
     * @return {@code false} when it is not
     */
    public boolean deleteExpired(String id, Instant now) {
        return jdbc.sql("DELETE FROM " + table.name() + " WHERE " + table.id() + " = ? AND " + table.state() + " = ? AND " + table.expires() + " <= ?")
                .params(id, states.open(), columns.column(now)).update() == 1;
    }

    /**
     * The declared bytes of all open uploads.
     *
     * @return their sum
     */
    public long declaredOpenBytes() {
        return jdbc.sql("SELECT COALESCE(SUM(" + table.declaredSize() + "), 0) FROM " + table.name() + " WHERE " + table.state() + " = ?")
                .params(states.open()).query(Long.class).single();
    }

    /**
     * Which of the storage keys a row of the table names.
     *
     * @param keys the keys to look for
     * @return those that are held
     */
    public Set<String> heldStorageKeys(Collection<String> keys) {
        Set<String> held = new LinkedHashSet<>();
        for (List<String> chunk : InLists.DEFAULT.chunks(keys)) {
            held.addAll(jdbc.sql("SELECT " + table.storageKey() + " FROM " + table.name() + " WHERE " + table.storageKey() + " IN (:keys)")
                    .param("keys", chunk).query((row, _) -> Objects.requireNonNull(row.getString(1))).list());
        }
        return held;
    }
}
