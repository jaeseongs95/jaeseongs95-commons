// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;

/**
 * Whether the database tells identifiers apart by case and accents ({@code Abc} and {@code abc} as two keys), which unique keys and lookups of identifiers rely on. The
 * collation is the operator's setting of the database; it is only read here.
 */
public final class IdentifierCollation {
    /** What {@link #inspect} could find out. */
    public enum Answer {
        /** The default collation and the columns of the current schema were read and compare exactly. */
        EXACT,
        /** The default collation or a column may find two different identifiers equal. */
        INEXACT,
        /** This library has no query for the product: nothing was checked. */
        NOT_CHECKED
    }

    /**
     * What the database answered.
     *
     * @param answer whether identifiers compare exactly, or nothing was checked
     * @param defaultInexact whether the default collation, the one a new column gets, does not tell case or accents apart
     * @param columns the columns of the current schema that do not tell texts apart exactly, as {@code table.column}; not asked when the default is inexact
     */
    public record Findings(Answer answer, boolean defaultInexact, List<String> columns) {
        /** Copies the list. */
        public Findings {
            columns = List.copyOf(columns);
        }
    }

    private IdentifierCollation() {
    }

    /**
     * Reads the database's default collation and the columns of its current schema. Nothing is refused, committed or rolled back. The default is asked first, so a new
     * database is answered before it has a table.
     *
     * @param connection the open connection
     * @return what was found; the collations of every product of {@link DatabaseProduct} are checked
     * @throws DatabaseException the mapped failure of a query
     */
    public static Findings inspect(Connection connection) {
        try {
            SqlDialect dialect = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect();
            Optional<String> defaultQuery = dialect.inexactDefaultCollationQuery();
            Optional<String> columnsQuery = dialect.inexactColumnsQuery();
            if (defaultQuery.isEmpty() || columnsQuery.isEmpty()) {
                return new Findings(Answer.NOT_CHECKED, false, List.of());
            }
            if (!firstColumn(connection, defaultQuery.get()).equals(List.of("0"))) {
                return new Findings(Answer.INEXACT, true, List.of());
            }
            List<String> columns = firstColumn(connection, columnsQuery.get());
            return new Findings(columns.isEmpty() ? Answer.EXACT : Answer.INEXACT, false, columns);
        } catch (SQLException failure) {
            throw SqlErrors.map(failure, false);
        }
    }

    /**
     * Refuses a database whose default collation, or a column of whose current schema, may find two different identifiers equal, as {@link #inspect} tells. A connection that
     * is in the caller's transaction is not rolled back.
     *
     * @param dataSource the database to ask
     * @return {@link Answer#EXACT}, or {@link Answer#NOT_CHECKED}
     * @throws DatabaseException {@link DatabaseFailure#DATABASE_COLLATION_INSENSITIVE}, whose details name the {@code columns} unless it is the default collation, or the
     *     mapped failure of a query
     */
    public static Answer require(DataSource dataSource) {
        return Probes.ask(dataSource, connection -> {
            Findings found = inspect(connection);
            if (found.defaultInexact()) {
                throw new DatabaseException(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, "The database's default collation does not tell case or accents apart.");
            }
            if (!found.columns().isEmpty()) {
                throw new DatabaseException(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, null, DatabaseException.Effect.NONE,
                        "These columns have a collation that does not tell texts apart exactly: " + String.join(", ", found.columns()), null,
                        Map.of("columns", found.columns()));
            }
            return found.answer();
        });
    }

    private static List<String> firstColumn(Connection connection, String query) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(query)) {
            List<String> values = new ArrayList<>();
            while (rows.next()) {
                values.add(rows.getString(1));
            }
            return values;
        }
    }
}
