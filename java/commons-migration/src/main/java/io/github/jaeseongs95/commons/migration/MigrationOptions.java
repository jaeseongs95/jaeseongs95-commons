// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * What the caller of {@link HistoryMigrator} decides.
 *
 * @param productName the product's name as a message to its administrator writes it
 * @param timePrecision how much of the time of an attempt is kept: seconds, milliseconds or microseconds. The history table the runner makes has a column of at least that precision; a table
 *     that is there keeps its column.
 * @param spelling how the text of a script reaches the database
 * @param placeholders the caller's own placeholders by name: {@code ${name}} outside quoted text and comments becomes the value. A name the translator knows is refused.
 * @param acceptedDigests earlier texts of released scripts that a database may have applied
 * @param columnTypes column types that replace the product's
 * @param target the database the statements are for, or {@code null} to take the product the connection names
 */
public record MigrationOptions(String productName, Timestamps timePrecision, ScriptSpelling spelling, Map<String, @Untainted String> placeholders,
        List<AcceptedDigest> acceptedDigests, ColumnTypeOverrides columnTypes, @Nullable SqlTarget target) {
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Set<String> BUILT_IN = Set.of("boolean", "true", "false", "smallint", "integer", "bigint", "clob", "date", "timestamp", "blob", "identity",
            "decimal", "char", "varchar", "nvarchar", "varbinary", "empty_text", "drop_index");

    /**
     * Copies the collections and refuses what the runner cannot keep.
     *
     * @throws IllegalArgumentException if {@code productName} is blank, the precision is finer than microseconds, or a placeholder name is no name or one the translator knows
     * @throws NullPointerException if a component other than {@code target} is {@code null}
     */
    public MigrationOptions {
        Objects.requireNonNull(productName, "productName");
        Objects.requireNonNull(timePrecision, "timePrecision");
        Objects.requireNonNull(spelling, "spelling");
        Objects.requireNonNull(columnTypes, "columnTypes");
        placeholders = Map.copyOf(placeholders);
        acceptedDigests = List.copyOf(acceptedDigests);
        if (productName.isBlank()) {
            throw new IllegalArgumentException("The product name must not be blank.");
        }
        if (timePrecision.precision() == ChronoUnit.NANOS) {
            throw new IllegalArgumentException("A history column keeps at most microseconds.");
        }
        for (String name : placeholders.keySet()) {
            if (!NAME.matcher(name).matches() || BUILT_IN.contains(name.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Not a placeholder name of the caller's own: " + name);
            }
        }
    }

    /**
     * Translated scripts, no placeholder, no accepted digest, no column type override, the product of the connection.
     *
     * @param productName the product's name as a message to its administrator writes it
     * @param timePrecision how much of the time of an attempt is kept
     * @return the options
     */
    public static MigrationOptions of(String productName, Timestamps timePrecision) {
        return new MigrationOptions(productName, timePrecision, ScriptSpelling.TRANSLATED, Map.of(), List.of(), ColumnTypeOverrides.EMPTY, null);
    }

    /**
     * These options with another spelling.
     *
     * @param other the spelling
     * @return the changed copy
     */
    public MigrationOptions withSpelling(ScriptSpelling other) {
        return new MigrationOptions(productName, timePrecision, other, placeholders, acceptedDigests, columnTypes, target);
    }

    /**
     * These options with other placeholders.
     *
     * @param other the values by name
     * @return the changed copy
     */
    public MigrationOptions withPlaceholders(Map<String, @Untainted String> other) {
        return new MigrationOptions(productName, timePrecision, spelling, other, acceptedDigests, columnTypes, target);
    }

    /**
     * These options with other accepted digests.
     *
     * @param other the accepted earlier texts
     * @return the changed copy
     */
    public MigrationOptions withAcceptedDigests(List<AcceptedDigest> other) {
        return new MigrationOptions(productName, timePrecision, spelling, placeholders, other, columnTypes, target);
    }

    /**
     * These options with other column type overrides.
     *
     * @param other the overrides
     * @return the changed copy
     */
    public MigrationOptions withColumnTypes(ColumnTypeOverrides other) {
        return new MigrationOptions(productName, timePrecision, spelling, placeholders, acceptedDigests, other, target);
    }

    /**
     * These options for a database the caller describes, not the one the connection names.
     *
     * @param other the target
     * @return the changed copy
     */
    public MigrationOptions withTarget(SqlTarget other) {
        return new MigrationOptions(productName, timePrecision, spelling, placeholders, acceptedDigests, columnTypes, Objects.requireNonNull(other, "target"));
    }
}
