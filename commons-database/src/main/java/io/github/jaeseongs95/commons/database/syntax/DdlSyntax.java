// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.util.List;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * The DDL and catalog queries of one database product, for the migration runner and the database dump. The defaults are ANSI SQL; a product's class overrides only what its product does not
 * take. Nothing here makes or calls a trigger, a stored function or a procedure. All names are fixed SQL that the caller wrote or quoted.
 */
public interface DdlSyntax {
    /**
     * One column: its name, the rest of its definition (type, default, nullability) and, when it is known apart from the definition, its data type alone, all fixed SQL. The type
     * is known for a column read from the catalog of a table; a product whose statement that changes a column takes the type and nothing else needs it ({@link #setNotNull}).
     *
     * @param name the fixed SQL column name
     * @param definition the column definition (type, default/identity, nullability)
     * @param type the column data type alone, or {@code null} when unknown apart from {@code definition}
     */
    record Column(@Untainted String name, @Untainted String definition, @Nullable @Untainted String type) {
        /**
         * A column written as a definition, whose type is not known apart from it.
         *
         * @param name the fixed SQL column name
         * @param definition the column definition
         */
        public Column(@Untainted String name, @Untainted String definition) {
            this(name, definition, null);
        }
    }

    /**
     * The statements that add columns to a table. ANSI: one {@code ALTER TABLE t ADD COLUMN a ..., ADD COLUMN b ...}.
     * Returns an empty list when {@code columns} is empty.
     *
     * @param table the fixed SQL table name
     * @param columns the columns to add
     * @return the DDL statements to execute
     */
    default List<@Untainted String> addColumns(@Untainted String table, List<Column> columns) {
        if (columns.isEmpty()) {
            return List.of();
        }
        StringBuilder sql = new StringBuilder("ALTER TABLE ").append(table);
        for (int at = 0; at < columns.size(); at++) {
            sql.append(at == 0 ? " " : ", ").append("ADD COLUMN ").append(columns.get(at).name()).append(' ').append(columns.get(at).definition());
        }
        return List.of(sql.toString());
    }

    /**
     * The statements that remove columns from a table and leave the table writable at once. ANSI: {@code ALTER TABLE t DROP COLUMN a} for each. A product whose table is left waiting for a
     * reorganisation that only a procedure or a command-line tool ends (Db2) rebuilds the table instead; {@code currentColumns} and {@code currentIndexes} are what it needs to.
     *
     * @param table the fixed SQL table name
     * @param columns the column names to drop
     * @param currentColumns current table columns (needed when rebuilding)
     * @param currentIndexes current table index/key recreation statements (needed when rebuilding)
     * @return the DDL statements to execute
     */
    default List<@Untainted String> dropColumns(@Untainted String table, List<@Untainted String> columns, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        return columns.stream().map(column -> "ALTER TABLE " + table + " DROP COLUMN " + column).toList();
    }

    /**
     * The statements that make a column that holds no NULL refuse one from now on, leaving the table writable at once. ANSI: {@code ALTER TABLE t ALTER COLUMN a SET NOT NULL}. A
     * product that restates the column takes its definition from {@code currentColumns}; one whose table is left waiting for a reorganisation (Db2) makes the table anew, for which it
     * takes {@code currentColumns} and {@code currentIndexes} as {@link #dropColumns} does.
     *
     * @param table the fixed SQL table name
     * @param column the column name to mark {@code NOT NULL}
     * @param currentColumns current table columns (needed when restating or rebuilding)
     * @param currentIndexes current table index/key recreation statements (needed when rebuilding)
     * @return the DDL statements to execute, or an empty list if already {@code NOT NULL} where detected
     */
    default List<@Untainted String> setNotNull(@Untainted String table, @Untainted String column, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        return List.of("ALTER TABLE " + table + " ALTER COLUMN " + column + " SET NOT NULL");
    }

    /**
     * Whether dropping a column or setting a column {@code NOT NULL} rebuilds the table anew (Db2).
     *
     * @return {@code true} when column changes require full table rebuild metadata (columns, identity next value, indexes)
     */
    default boolean rebuildsOnColumnChange() {
        return false;
    }

    /**
     * Whether {@link #setNotNull} inspects {@code currentColumns} to restate the column definition or avoid redundant modification.
     *
     * @return {@code true} when callers should supply {@code currentColumns} to {@link #setNotNull}
     */
    default boolean needsColumnMetadataForSetNotNull() {
        return false;
    }

    /**
     * The column of that name among {@code columns}, ignoring optional surrounding identifier quotes ({@code "..."}, {@code [...]}, {@code `...`}) and letter case; refused when the table has none.
     *
     * @param table the table name (for diagnostics)
     * @param column the column name to look up
     * @param columns the table's current columns
     * @return the matching column
     * @throws IllegalArgumentException if no column matches
     */
    static Column columnNamed(String table, String column, List<Column> columns) {
        String target = unquoteIdentifier(column);
        return columns.stream().filter(each -> unquoteIdentifier(each.name()).equalsIgnoreCase(target)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The table " + table + " has no column " + column));
    }

    /**
     * Whether a column definition already contains an unquoted {@code NOT NULL} constraint, ignoring single-quoted SQL string literals (with {@code ''} escapes).
     *
     * @param definition the SQL column definition text
     * @return {@code true} if an unquoted {@code NOT NULL} clause is present
     */
    static boolean hasNotNull(String definition) {
        StringBuilder outside = new StringBuilder(definition.length());
        boolean inLiteral = false;
        for (int i = 0; i < definition.length(); i++) {
            char c = definition.charAt(i);
            if (inLiteral) {
                if (c == '\'') {
                    if (i + 1 < definition.length() && definition.charAt(i + 1) == '\'') {
                        i++;
                    } else {
                        inLiteral = false;
                    }
                }
            } else if (c == '\'') {
                inLiteral = true;
                outside.append("''");
            } else {
                outside.append(c);
            }
        }
        return containsNotNullTokenPair(outside);
    }

    private static boolean containsNotNullTokenPair(CharSequence text) {
        int len = text.length();
        int i = 0;
        while (i < len) {
            if (!isWordChar(text.charAt(i))) {
                i++;
                continue;
            }
            int wordStart = i;
            while (i < len && isWordChar(text.charAt(i))) {
                i++;
            }
            if (i - wordStart == 3 && regionEqualsIgnoreCase(text, wordStart, "NOT")) {
                int j = i;
                while (j < len && Character.isWhitespace(text.charAt(j))) {
                    j++;
                }
                if (j > i && j < len && isWordChar(text.charAt(j))) {
                    int nextStart = j;
                    while (j < len && isWordChar(text.charAt(j))) {
                        j++;
                    }
                    if (j - nextStart == 4 && regionEqualsIgnoreCase(text, nextStart, "NULL")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static boolean regionEqualsIgnoreCase(CharSequence text, int start, String expected) {
        for (int k = 0; k < expected.length(); k++) {
            if (Character.toUpperCase(text.charAt(start + k)) != expected.charAt(k)) {
                return false;
            }
        }
        return true;
    }

    private static String unquoteIdentifier(String identifier) {
        if (identifier.length() >= 2) {
            char first = identifier.charAt(0);
            char last = identifier.charAt(identifier.length() - 1);
            if (first == '"' && last == '"') {
                return identifier.substring(1, identifier.length() - 1).replace("\"\"", "\"");
            }
            if (first == '[' && last == ']') {
                return identifier.substring(1, identifier.length() - 1).replace("]]", "]");
            }
            if (first == '`' && last == '`') {
                return identifier.substring(1, identifier.length() - 1).replace("``", "`");
            }
        }
        return identifier;
    }

    /**
     * The statement that removes an index, for the scripts' {@code ${drop_index(schema, table, index)}}. The standard has none. Here {@code DROP INDEX schema.index}; a product whose
     * index names belong to the table answers its own form.
     *
     * @param schema the fixed SQL schema name
     * @param table the fixed SQL table name
     * @param index the fixed SQL index name
     * @return the {@code DROP INDEX} statement
     */
    default @Untainted String dropIndex(@Untainted String schema, @Untainted String table, @Untainted String index) {
        return "DROP INDEX " + schema + "." + index;
    }

    /**
     * The statement that makes the schema, or empty where the product makes no schema by a statement (Oracle: a schema is a user the administrator made). ANSI: {@code CREATE SCHEMA}.
     *
     * @param schema the fixed SQL schema name
     * @return the {@code CREATE SCHEMA} statement, or empty
     */
    default Optional<@Untainted String> createSchema(@Untainted String schema) {
        return Optional.of("CREATE SCHEMA " + schema);
    }

    /**
     * A query of one row whose one column is 1 when the schema exists, else no row. ANSI: {@code INFORMATION_SCHEMA.SCHEMATA}, in upper case because a case-sensitive SQL Server collation requires it.
     *
     * @param schema the fixed SQL schema name
     * @return the existence query
     */
    default @Untainted String schemaExistsQuery(@Untainted String schema) {
        return "SELECT 1 FROM INFORMATION_SCHEMA.SCHEMATA WHERE SCHEMA_NAME = '" + schema + "'";
    }

    /**
     * The number of bytes of a text, in an old script. ANSI: {@code OCTET_LENGTH(x)}.
     *
     * @param expression fixed SQL text expression
     * @return the byte-length expression
     */
    default @Untainted String octetLength(@Untainted String expression) {
        return "OCTET_LENGTH(" + expression + ")";
    }

    /**
     * The part of a text from a 1-based position, of a length, in an old script. ANSI: {@code SUBSTRING(x FROM a FOR b)}.
     *
     * @param expression fixed SQL text expression
     * @param from fixed SQL 1-based start expression
     * @param length fixed SQL length expression
     * @return the substring expression
     */
    default @Untainted String substring(@Untainted String expression, @Untainted String from, @Untainted String length) {
        return "SUBSTRING(" + expression + " FROM " + from + " FOR " + length + ")";
    }

    /**
     * The 1-based position of a text in another, 0 when it is not there, in an old script. ANSI: {@code POSITION(a IN b)}.
     *
     * @param sought fixed SQL sought expression
     * @param within fixed SQL target expression
     * @return the position expression
     */
    default @Untainted String position(@Untainted String sought, @Untainted String within) {
        return "POSITION(" + sought + " IN " + within + ")";
    }

    /**
     * The condition that a text (any length, the scripts' {@code ${empty_text(column)}}) is empty, for a script that turns an empty text into its own marker. The ANSI comparison
     * {@code = ''} is the default; a product that cannot compare a long text with {@code =}, that pads the shorter text with spaces before comparing, or that stores the empty text
     * as NULL, answers its own test, so that a text of spaces is never taken for the empty one.
     *
     * @param expression fixed SQL text expression
     * @return the empty-text predicate
     */
    default @Untainted String emptyText(@Untainted String expression) {
        return expression + " = ''";
    }

    /**
     * Whether {@code ON DELETE CASCADE} of an old script's foreign key is kept (the later scripts take the foreign keys away again).
     *
     * @return {@code true} if {@code ON DELETE CASCADE} is preserved
     */
    default boolean keepsCascade() {
        return true;
    }

    /**
     * Whether a DDL statement commits the open transaction at once, so that a failed script may leave a part of its changes behind.
     *
     * @return {@code true} if DDL triggers an implicit commit
     */
    boolean ddlCommitsImmediately();

    /**
     * The CHECK constraints of the tables of a schema: the table, the name of the constraint and its condition, in the order of the names.
     *
     * @param schema the fixed SQL schema name
     * @return the CHECK constraints query
     */
    @Untainted String checksQuery(@Untainted String schema);

    /**
     * The statement that makes an identity column give out {@code next} as its next value after rows were written with their own values; empty where the product moves it itself.
     *
     * @param table the fixed SQL table name
     * @param column the fixed SQL identity column name
     * @param next the next value to generate
     * @return the restart statement, or empty
     */
    Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, long next);

    /**
     * A query of one row and one column, the next value the identity column would give out, for a rebuild that has to go on from it (a value of a removed row is not given out
     * again); the value may be null. Empty where no table is rebuilt.
     *
     * @param schema the fixed SQL schema name
     * @param table the fixed SQL table name
     * @param column the fixed SQL identity column name
     * @return the catalog query, or empty
     */
    default Optional<@Untainted String> identityNextValueQuery(@Untainted String schema, @Untainted String table, @Untainted String column) {
        return Optional.empty();
    }

    /**
     * Parameterized form of {@link #identityNextValueQuery(String, String, String)} with three positional {@code ?} bind parameters ({@code schema}, {@code table},
     * {@code column}), avoiding SQL literal interpolation for runtime catalog lookups.
     *
     * @return the parameterized catalog query, or empty where no table is rebuilt
     */
    default Optional<@Untainted String> identityNextValueQuery() {
        return Optional.empty();
    }

    /**
     * A query of the columns of a table, each a row of its name and its default as SQL text (NULL for none), for a product whose driver does not answer the default as JDBC says:
     * {@link java.sql.DatabaseMetaData#getColumns} gives {@code COLUMN_DEF} as SQL text, a text value in single quotes. Empty: that catalog answer is read. The names are the stored ones.
     *
     * @param schema the fixed SQL schema name
     * @param table the fixed SQL table name
     * @return the defaults query, or empty
     */
    default Optional<@Untainted String> columnDefaultsQuery(@Untainted String schema, @Untainted String table) {
        return Optional.empty();
    }

    /**
     * Parameterized form of {@link #columnDefaultsQuery(String, String)} with two positional {@code ?} bind parameters ({@code schema}, {@code table}), avoiding SQL literal
     * interpolation for runtime catalog lookups.
     *
     * @return the parameterized defaults query, or empty
     */
    default Optional<@Untainted String> columnDefaultsQuery() {
        return Optional.empty();
    }

    /**
     * The statement that lets a row be written with its own value of the identity column, or ends that; empty where the product needs none. It is a session setting: run it as a
     * plain statement ({@link java.sql.Statement#execute}) on the connection that writes the rows. SQL Server runs a prepared statement in a batch of its own (sp_executesql), and
     * a SET made there ends with it (<a href="https://learn.microsoft.com/en-us/sql/relational-databases/system-stored-procedures/sp-executesql-transact-sql">sp_executesql</a>).
     *
     * @param table the fixed SQL table name
     * @param on {@code true} to allow explicit identity inserts, {@code false} to disable
     * @return the toggle statement, or empty
     */
    default Optional<@Untainted String> identityInsert(@Untainted String table, boolean on) {
        return Optional.empty();
    }
}
