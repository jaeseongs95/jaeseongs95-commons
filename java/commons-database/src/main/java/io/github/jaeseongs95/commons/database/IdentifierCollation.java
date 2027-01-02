// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;

/**
 * Whether the database tells identifiers apart by case and accents ({@code Abc} and {@code abc} as two keys), which unique keys and lookups of identifiers rely on. The
 * collation is the operator's setting of the database; it is only read here.
 */
public final class IdentifierCollation {
    /** What {@link #require} could find out. */
    public enum Answer {
        /** The default collation and the columns of the current schema were read and compare exactly. */
        EXACT,
        /** This library has no query for the product: nothing was checked. */
        NOT_CHECKED
    }

    private IdentifierCollation() {
    }

    /**
     * Refuses a database whose default collation, the one a new column gets, or a column of whose current schema may find two different identifiers equal. The default is asked
     * first, so a new database is refused before it has a table. Nothing is committed or rolled back.
     *
     * @param connection the open connection
     * @return whether the product's collation was checked; PostgreSQL's is
     * @throws DatabaseException {@link DatabaseFailure#DATABASE_COLLATION_INSENSITIVE}, or the mapped failure of a query
     */
    public static Answer require(Connection connection) {
        try {
            SqlDialect dialect = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect();
            Optional<String> defaultQuery = dialect.inexactDefaultCollationQuery();
            Optional<String> columnsQuery = dialect.inexactColumnsQuery();
            if (defaultQuery.isEmpty() || columnsQuery.isEmpty()) {
                return Answer.NOT_CHECKED;
            }
            if (!firstColumn(connection, defaultQuery.get()).equals(List.of("0"))) {
                throw new DatabaseException(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, "The database's default collation does not tell case or accents apart.");
            }
            List<String> columns = firstColumn(connection, columnsQuery.get());
            if (!columns.isEmpty()) {
                throw new DatabaseException(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE,
                        "These columns have a collation that does not tell texts apart exactly: " + String.join(", ", columns));
            }
            return Answer.EXACT;
        } catch (SQLException failure) {
            throw SqlErrors.map(failure, false);
        }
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
