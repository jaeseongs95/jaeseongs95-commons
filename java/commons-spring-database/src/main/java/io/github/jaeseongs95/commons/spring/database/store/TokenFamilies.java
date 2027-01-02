// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.InLists;
import io.github.jaeseongs95.commons.database.SqlClauses;
import io.github.jaeseongs95.commons.database.Statements;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;

/**
 * Token families and their single-use, rotating tokens (sessions, OAuth refresh tokens): a family is live while it is not revoked and its expiry is later than now; a token
 * is used by rotating it once. The application owns the two tables and inserts and reads their rows; the names are checked when the object is made and every value is bound.
 * A statement joins the caller's transaction and fails with Spring's exceptions. A path that changes several families changes them one row at a time in the order of their
 * ids ({@link String#compareTo}), so two such paths do not deadlock on them; the pruning needs READ COMMITTED to see what committed while it worked.
 */
public final class TokenFamilies {
    /**
     * The family table.
     *
     * @param name the table, with or without its schema
     * @param id the id of a family, a text
     * @param created when it was made
     * @param expires its expiry
     * @param touched when it was last used
     * @param revoked when it was revoked, null while it was not
     * @param revokedBy who revoked it
     * @param reason why
     */
    public record Family(@Untainted String name, @Untainted String id, @Untainted String created, @Untainted String expires, @Untainted String touched, @Untainted String revoked,
            @Untainted String revokedBy, @Untainted String reason) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Family {
            Statements.requireTable(name);
            List.of(id, created, expires, touched, revoked, revokedBy, reason).forEach(Statements::requireColumn);
        }
    }

    /**
     * The token table.
     *
     * @param name the table, with or without its schema
     * @param hash the digest a token is found by
     * @param family the id of its family
     * @param issued when it was issued
     * @param rotated when it was used, null while it was not
     */
    public record Token(@Untainted String name, @Untainted String hash, @Untainted String family, @Untainted String issued, @Untainted String rotated) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Token {
            Statements.requireTable(name);
            List.of(hash, family, issued, rotated).forEach(Statements::requireColumn);
        }
    }

    /**
     * What a pruning deleted.
     *
     * @param families the families
     * @param tokens their tokens
     */
    public record Pruned(int families, int tokens) {
    }

    /** What a pruning does about the tokens of a family that were not used yet. */
    public enum OpenTokens {
        /** Their rows are locked first; a family with an unused token that could not be locked (it is being used) is left. */
        LOCK_FIRST,
        /** They are deleted with their family. */
        IGNORE
    }

    private record Unrotated(String family, String hash) {
    }

    private final JdbcClient jdbc;
    private final ConnectedDialect dialect;
    private final UtcTimestampColumns columns;
    private final Family family;
    private final Token token;

    /**
     * Creates the statements of one pair of tables.
     *
     * @param jdbc the client of the application's store
     * @param dialect the dialect of its database
     * @param columns the conversion of its timestamp columns
     * @param family the family table
     * @param token the token table
     */
    public TokenFamilies(JdbcClient jdbc, ConnectedDialect dialect, UtcTimestampColumns columns, Family family, Token token) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.columns = Objects.requireNonNull(columns, "columns");
        this.family = Objects.requireNonNull(family, "family");
        this.token = Objects.requireNonNull(token, "token");
    }

    /**
     * Uses a token that was not used.
     *
     * @param hash the token
     * @param at the time of the use
     * @return {@code true} for the one call that used it
     */
    public boolean rotate(String hash, Instant at) {
        return jdbc.sql("UPDATE " + token.name() + " SET " + token.rotated() + " = ? WHERE " + token.hash() + " = ? AND " + token.rotated() + " IS NULL")
                .params(columns.column(at), hash).update() == 1;
    }

    /**
     * {@link #rotate}, writing the time the token was issued when that is later than {@code at} (the clock was set back).
     *
     * @param hash the token
     * @param at the time of the use
     * @return {@code true} for the one call that used it
     */
    public boolean rotateNotBeforeIssue(String hash, Instant at) {
        return jdbc.sql("UPDATE " + token.name() + " SET " + SqlClauses.setNotBefore(token.rotated(), token.issued(), ":at") + " WHERE " + token.hash() + " = :hash AND "
                + token.rotated() + " IS NULL")
                .param("at", columns.column(at)).param("hash", hash).update() == 1;
    }

    /**
     * Locks the row of a token until the transaction ends while it was not used (a write that changes nothing).
     *
     * @param hash the token
     * @return {@code false} when it was used or is not there
     */
    public boolean lockUnrotated(String hash) {
        return jdbc.sql("UPDATE " + token.name() + " SET " + token.rotated() + " = NULL WHERE " + token.hash() + " = ? AND " + token.rotated() + " IS NULL")
                .params(hash).update() == 1;
    }

    /**
     * Locks the row of a family until the transaction ends while it is live, changing nothing.
     *
     * @param familyId the family
     * @param now the time of the call
     * @return {@code false} when it is revoked, expired or not there
     */
    public boolean lockLive(String familyId, Instant now) {
        return jdbc.sql("UPDATE " + family.name() + " SET " + family.touched() + " = " + family.touched() + " WHERE " + family.id() + " = ? AND " + family.revoked()
                + " IS NULL AND " + family.expires() + " > ?")
                .params(familyId, columns.column(now)).update() == 1;
    }

    /**
     * Records the use of a live family, and so locks its row.
     *
     * @param familyId the family
     * @param at the time of the use
     * @return {@code false} when it is revoked, expired or not there
     */
    public boolean touch(String familyId, Instant at) {
        LocalDateTime time = columns.column(at);
        return jdbc.sql("UPDATE " + family.name() + " SET " + family.touched() + " = ? WHERE " + family.id() + " = ? AND " + family.revoked() + " IS NULL AND "
                + family.expires() + " > ?")
                .params(time, familyId, time).update() == 1;
    }

    /**
     * Brings the expiry of a family forward to {@code at} when it is later; it never moves later.
     *
     * @param familyId the family
     * @param at the new latest expiry
     * @return whether the row changed
     */
    public boolean capExpiry(String familyId, Instant at) {
        LocalDateTime time = columns.column(at);
        return jdbc.sql("UPDATE " + family.name() + " SET " + family.expires() + " = ? WHERE " + family.id() + " = ? AND " + family.expires() + " > ?")
                .params(time, familyId, time).update() == 1;
    }

    /**
     * Revokes a family that was not revoked; the time written is never before the time it was made.
     *
     * @param familyId the family
     * @param at the time of the revocation
     * @param by who revokes it
     * @param reason why
     * @return {@code true} when this call revoked it
     */
    public boolean revoke(String familyId, Instant at, String by, String reason) {
        return jdbc.sql("UPDATE " + family.name() + " SET " + SqlClauses.setNotBefore(family.revoked(), family.created(), ":at") + ", " + family.revokedBy() + " = :by, "
                + family.reason() + " = :reason WHERE " + family.id() + " = :id AND " + family.revoked() + " IS NULL")
                .param("at", columns.column(at)).param("by", by).param("reason", reason).param("id", familyId).update() == 1;
    }

    /**
     * Revokes every family that was not revoked and has the values of {@code match}, one row at a time in the order of the ids.
     *
     * @param match columns the families must equal, none for every family; an {@link Instant} is bound as the UTC fields
     * @param liveAt when given, only the families that have not expired at it
     * @param at the time of the revocation
     * @param by who revokes them
     * @param reason why
     * @return the number of families this call revoked
     */
    public int revokeMatching(Map<@Untainted String, Object> match, @Nullable Instant liveAt, Instant at, String by, String reason) {
        List<Object> parameters = new ArrayList<>();
        StringBuilder select = new StringBuilder("SELECT ").append(family.id()).append(" FROM ").append(family.name()).append(" WHERE ").append(family.revoked())
                .append(" IS NULL");
        if (liveAt != null) {
            select.append(" AND ").append(family.expires()).append(" > ?");
            parameters.add(columns.column(liveAt));
        }
        select.append(StoreSql.match(parameters, match, columns));
        List<String> ids = jdbc.sql(select.toString()).params(parameters).query((row, _) -> Objects.requireNonNull(row.getString(1))).list();
        int revoked = 0;
        for (String id : ids.stream().sorted().toList()) {
            if (revoke(id, at, by, reason)) {
                revoked++;
            }
        }
        return revoked;
    }

    /**
     * Deletes at most {@code batch} families that were revoked, or expired without being revoked, before {@code cutoff}, the earliest expiry first, with their tokens. The
     * families are chosen without locks; each is then locked, in the order of the ids and only while it still qualifies (one revoked meanwhile is kept for its retention),
     * before its tokens and it are deleted.
     *
     * @param cutoff the end of the retention
     * @param batch the most families; nothing is done when it is 0 or less
     * @param open what to do about unused tokens
     * @return what was deleted
     */
    public Pruned prune(Instant cutoff, int batch, OpenTokens open) {
        Objects.requireNonNull(open, "open");
        if (batch <= 0) {
            return new Pruned(0, 0);
        }
        String over = "((" + family.revoked() + " IS NOT NULL AND " + family.revoked() + " < :cutoff) OR (" + family.revoked() + " IS NULL AND " + family.expires()
                + " < :cutoff))";
        String select = "SELECT " + family.id() + " FROM " + family.name() + " WHERE " + over + " ORDER BY " + family.expires() + " ASC, " + family.id() + " ASC";
        LocalDateTime time = columns.column(cutoff);
        List<String> ids = jdbc.sql(dialect.applyLimit(select, ":rows")).param("cutoff", time).param("rows", batch)
                .query((row, _) -> Objects.requireNonNull(row.getString(1))).list().stream().sorted().toList();
        Set<String> inUse = open == OpenTokens.LOCK_FIRST ? lockOpenTokens(ids) : Set.of();
        int families = 0;
        int tokens = 0;
        for (String id : ids) {
            if (inUse.contains(id) || jdbc.sql("UPDATE " + family.name() + " SET " + family.expires() + " = " + family.expires() + " WHERE " + family.id()
                    + " = :id AND " + over).param("id", id).param("cutoff", time).update() == 0) {
                continue;
            }
            tokens += jdbc.sql("DELETE FROM " + token.name() + " WHERE " + token.family() + " = ?").params(id).update();
            families += jdbc.sql("DELETE FROM " + family.name() + " WHERE " + family.id() + " = ?").params(id).update();
        }
        return new Pruned(families, tokens);
    }

    /**
     * Locks the unused tokens of the families, in the order of their digests, and answers the families to leave: one with a token that another transaction used meanwhile,
     * or with a token that appeared while the others were locked.
     */
    private Set<String> lockOpenTokens(List<String> ids) {
        Set<String> leave = new HashSet<>();
        Set<String> locked = new HashSet<>();
        List<Unrotated> open = unrotated(ids);
        open.sort(Comparator.comparing(Unrotated::hash));
        for (Unrotated each : open) {
            if (lockUnrotated(each.hash())) {
                locked.add(each.hash());
            } else {
                leave.add(each.family());
            }
        }
        for (Unrotated each : unrotated(ids.stream().filter(id -> !leave.contains(id)).toList())) {
            if (!locked.contains(each.hash())) {
                leave.add(each.family());
            }
        }
        return leave;
    }

    private List<Unrotated> unrotated(List<String> ids) {
        List<Unrotated> found = new ArrayList<>();
        for (List<String> chunk : InLists.DEFAULT.chunks(ids)) {
            found.addAll(jdbc.sql("SELECT " + token.family() + ", " + token.hash() + " FROM " + token.name() + " WHERE " + token.family() + " IN (:ids) AND "
                    + token.rotated() + " IS NULL")
                    .param("ids", chunk)
                    .query((row, _) -> new Unrotated(row.getString(1), row.getString(2)))
                    .list());
        }
        return found;
    }
}
