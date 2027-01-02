// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * The DDL and catalog queries of one database product, for the migration runner and the database dump. The defaults are ANSI SQL; a product's class overrides only what its product does not
 * take. Nothing here makes or calls a trigger, a stored function or a procedure. All names are fixed SQL that the caller wrote or quoted.
 */
public interface DdlSyntax {
    /**
     * Whether the product reads {@code $$...$$} and {@code $tag$...$tag$} as a quoted string, so that the statements of a script are not split inside one.
     *
     * @return {@code true} when the product has dollar quoting; by default {@code false}
     */
    default boolean dollarQuotes() {
        return false;
    }

    /**
     * One column: its name, the rest of its definition (type, default, nullability) and, when it is known apart from the definition, its data type alone, all fixed SQL. The type
     * is known for a column read from the catalog of a table; a product whose statement that changes a column takes the type and nothing else needs it ({@link #setNotNull}).
     *
     * @param name the fixed SQL column name
     * @param definition the column definition (type, default/identity, nullability)
     * @param type the column data type alone, or {@code null} when unknown apart from {@code definition}
     * @param trailing the clauses that stand after the nullability in a restated definition (comment, check of the column), with their leading space; empty when there are none
     */
    record Column(@Untainted String name, @Untainted String definition, @Nullable @Untainted String type, @Untainted String trailing) {
        /**
         * A column with no clause after its nullability.
         *
         * @param name the fixed SQL column name
         * @param definition the column definition
         * @param type the column data type alone, or {@code null} when unknown apart from {@code definition}
         */
        public Column(@Untainted String name, @Untainted String definition, @Nullable @Untainted String type) {
            this(name, definition, type, "");
        }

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
     * Sort direction for an indexed column.
     */
    enum SortDirection {
        /** Ascending index key order. */
        ASC,
        /** Descending index key order. */
        DESC
    }

    /**
     * One column entry in an {@link IndexDefinition}, pairing an ASCII unquoted identifier with its
     * sort direction.
     *
     * @param column the ASCII unquoted column identifier
     * @param direction the column sort direction
     */
    record IndexColumn(@Untainted String column, SortDirection direction) {
        /**
         * Validates the column identifier and direction.
         *
         * @throws IllegalArgumentException if {@code column} is not a simple ASCII identifier
         * @throws NullPointerException if {@code direction} is {@code null}
         */
        public IndexColumn {
            requireSimpleIdentifier(column, "column");
            Objects.requireNonNull(direction, "direction");
        }

        /**
         * Creates an ascending index column entry.
         *
         * @param column the ASCII unquoted column identifier
         * @throws IllegalArgumentException if {@code column} is not a simple ASCII identifier
         */
        public IndexColumn(@Untainted String column) {
            this(column, SortDirection.ASC);
        }
    }

    /**
     * Structured definition of a database index for cross-DBMS {@code CREATE [UNIQUE] INDEX}
     * generation.
     *
     * <p>For cross-DBMS semantic equivalence, {@code unique == true} is contracted for
     * {@code NOT NULL} column sets only: SQL Server, Db2, and Oracle descending unique indexes
     * reject multiple {@code NULL} entries while other supported engines allow them.
     *
     * @param schema optional ASCII unquoted schema identifier, or {@code null} for the default schema
     * @param table the ASCII unquoted table identifier
     * @param name the ASCII unquoted index identifier
     * @param columns non-empty list of indexed columns with unique names ignoring ASCII case
     * @param unique {@code true} to declare a {@code UNIQUE} index
     */
    record IndexDefinition(@Nullable @Untainted String schema, @Untainted String table, @Untainted String name, List<IndexColumn> columns, boolean unique) {
        /**
         * Validates identifiers, non-emptiness, and column uniqueness (ASCII case-insensitive), and
         * defensively copies {@code columns}.
         *
         * @throws IllegalArgumentException if any identifier is invalid, {@code columns} is empty,
         *     or duplicate column names appear ignoring ASCII case
         * @throws NullPointerException if {@code columns} or any element is {@code null}
         */
        public IndexDefinition {
            if (schema != null) {
                requireSimpleIdentifier(schema, "schema");
            }
            requireSimpleIdentifier(table, "table");
            requireSimpleIdentifier(name, "name");
            Objects.requireNonNull(columns, "columns");
            if (columns.isEmpty()) {
                throw new IllegalArgumentException("At least one index column is required.");
            }
            columns = List.copyOf(columns);
            Set<String> seen = new HashSet<>(columns.size());
            for (IndexColumn column : columns) {
                if (!seen.add(column.column().toUpperCase(Locale.ROOT))) {
                    throw new IllegalArgumentException("Duplicate index column.");
                }
            }
        }
    }

    /**
     * Structured reference to an existing index for cross-DBMS {@code DROP INDEX} generation.
     *
     * @param schema optional ASCII unquoted schema identifier, or {@code null} for the default schema
     * @param table the ASCII unquoted table identifier
     * @param name the ASCII unquoted index identifier
     */
    record IndexRef(@Nullable @Untainted String schema, @Untainted String table, @Untainted String name) {
        /**
         * Validates the optional schema, table, and index identifiers.
         *
         * @throws IllegalArgumentException if any provided identifier is not a simple ASCII identifier
         */
        public IndexRef {
            if (schema != null) {
                requireSimpleIdentifier(schema, "schema");
            }
            requireSimpleIdentifier(table, "table");
            requireSimpleIdentifier(name, "name");
        }
    }

    /**
     * Validates that {@code value} is an ASCII unquoted simple SQL identifier matching
     * {@code ^[A-Za-z_][A-Za-z0-9_]*$}. The raw value is never included in the exception message.
     *
     * @param value the candidate SQL identifier
     * @param kind the identifier role name used in the error message (for example {@code "table"})
     * @throws IllegalArgumentException if {@code value} is {@code null}, blank, or contains
     *     disallowed characters
     */
    static void requireSimpleIdentifier(@Nullable @Untainted String value, String kind) {
        if (value == null || value.isEmpty() || !isSimpleIdentifierStart(value.charAt(0))) {
            throw new IllegalArgumentException("Invalid SQL " + kind + " identifier.");
        }
        for (int i = 1; i < value.length(); i++) {
            if (!isSimpleIdentifierPart(value.charAt(i))) {
                throw new IllegalArgumentException("Invalid SQL " + kind + " identifier.");
            }
        }
    }

    private static boolean isSimpleIdentifierStart(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '_';
    }

    private static boolean isSimpleIdentifierPart(char c) {
        return isSimpleIdentifierStart(c) || (c >= '0' && c <= '9');
    }

    /**
     * Formats a {@code CREATE [UNIQUE] INDEX} statement for {@code index}, optionally qualifying
     * the index name with its schema.
     *
     * @param index the validated index definition
     * @param qualifyIndexName {@code true} to emit {@code schema.name} before {@code ON} when
     *     {@code index.schema()} is non-null
     * @return the {@code CREATE INDEX} SQL statement
     * @throws NullPointerException if {@code index} is {@code null}
     */
    static @Untainted String formatCreateIndex(IndexDefinition index, boolean qualifyIndexName) {
        Objects.requireNonNull(index, "index");
        StringBuilder sql = new StringBuilder("CREATE ");
        if (index.unique()) {
            sql.append("UNIQUE ");
        }
        sql.append("INDEX ");
        if (qualifyIndexName && index.schema() != null) {
            sql.append(index.schema()).append('.');
        }
        sql.append(index.name()).append(" ON ");
        if (index.schema() != null) {
            sql.append(index.schema()).append('.');
        }
        sql.append(index.table()).append(" (");
        List<IndexColumn> columns = index.columns();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            IndexColumn column = columns.get(i);
            sql.append(column.column());
            if (column.direction() == SortDirection.DESC) {
                sql.append(" DESC");
            }
        }
        sql.append(')');
        return sql.toString();
    }

    /**
     * Formats an {@code ALTER TABLE <table> <prefix><col def>, ...<suffix>} statement for a
     * product that adds columns in a single list. Returns an empty list when {@code columns} is
     * empty.
     *
     * @param table the fixed SQL table name
     * @param columns the columns to add
     * @param prefix clause opening text after the table name (for example {@code " ADD ("})
     * @param suffix clause closing text (for example {@code ")"})
     * @return a single-element list containing the statement, or an empty list
     */
    static List<@Untainted String> formatAddColumns(@Untainted String table, List<Column> columns, @Untainted String prefix, @Untainted String suffix) {
        if (columns.isEmpty()) {
            return List.of();
        }
        StringBuilder added = new StringBuilder("ALTER TABLE ").append(table).append(prefix);
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                added.append(", ");
            }
            Column column = columns.get(i);
            added.append(column.name()).append(' ').append(column.definition());
        }
        added.append(suffix);
        return List.of(added.toString());
    }

    /**
     * Emits a three-argument substring function call ({@code <functionName>(expr, from, length<suffix>})
     * to {@code sink}, validating that none of the arguments is {@code null}.
     *
     * @param sink the SQL fragment sink
     * @param functionName the SQL function name (for example {@code "SUBSTRING"} or {@code "SUBSTR"})
     * @param emitExpr callback that emits the source string expression
     * @param emitFrom callback that emits the 1-based start offset expression
     * @param emitLength callback that emits the character length expression
     * @param suffix closing call fragment (for example {@code ")"} or {@code ", CODEUNITS32)"})
     * @throws NullPointerException if any argument is {@code null}
     */
    static void emitSubstringCall(
            SqlFragmentSink sink,
            @Untainted String functionName,
            Runnable emitExpr,
            Runnable emitFrom,
            Runnable emitLength,
            @Untainted String suffix) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(functionName, "functionName");
        Objects.requireNonNull(emitExpr, "emitExpr");
        Objects.requireNonNull(emitFrom, "emitFrom");
        Objects.requireNonNull(emitLength, "emitLength");
        Objects.requireNonNull(suffix, "suffix");
        sink.text(functionName);
        sink.text("(");
        emitExpr.run();
        sink.text(", ");
        emitFrom.run();
        sink.text(", ");
        emitLength.run();
        sink.text(suffix);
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
     * Whether a column definition already contains the constraint {@code NOT NULL}: the two words outside quotes and parentheses, and not as part of {@code IS NOT NULL}
     * (the condition of a {@code CHECK} or of a generated value says nothing about the column).
     *
     * @param definition the SQL column definition text
     * @return {@code true} if the column is declared {@code NOT NULL}
     */
    static boolean hasNotNull(String definition) {
        return containsNotNullConstraint(outsideQuotesAndParentheses(definition));
    }

    /** The definition without the text inside parentheses; a quoted literal or name is left as an empty pair of its quotes. */
    private static CharSequence outsideQuotesAndParentheses(String definition) {
        StringBuilder outside = new StringBuilder(definition.length());
        int depth = 0;
        char closing = 0;
        for (int i = 0; i < definition.length(); i++) {
            char c = definition.charAt(i);
            if (closing != 0) {
                if (c == closing) {
                    if (i + 1 < definition.length() && definition.charAt(i + 1) == closing) {
                        i++;
                    } else {
                        closing = 0;
                    }
                }
            } else if (c == '\'' || c == '"' || c == '`') {
                closing = c;
                if (depth == 0) {
                    outside.append(c).append(c);
                }
            } else if (c == '(') {
                depth++;
                outside.append(' ');
            } else if (c == ')') {
                depth--;
                outside.append(' ');
            } else if (depth == 0) {
                outside.append(c);
            }
        }
        return outside;
    }

    private static boolean containsNotNullConstraint(CharSequence text) {
        int len = text.length();
        int i = 0;
        boolean afterIs = false;
        while (i < len) {
            if (!isWordChar(text.charAt(i))) {
                i++;
                continue;
            }
            int wordStart = i;
            while (i < len && isWordChar(text.charAt(i))) {
                i++;
            }
            if (!afterIs && i - wordStart == 3 && regionEqualsIgnoreCase(text, wordStart, "NOT")) {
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
            afterIs = i - wordStart == 2 && regionEqualsIgnoreCase(text, wordStart, "IS");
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
     * Builds the {@code CREATE [UNIQUE] INDEX} statement for {@code index}. The default form
     * schema-qualifies the index name when {@code index.schema()} is non-null (Oracle, Db2, H2).
     *
     * @param index the validated index definition
     * @return the {@code CREATE INDEX} SQL statement
     * @throws NullPointerException if {@code index} is {@code null}
     */
    default @Untainted String createIndex(IndexDefinition index) {
        return formatCreateIndex(index, true);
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
     * Builds the {@code DROP INDEX} statement for a validated {@link IndexRef}. The default form
     * emits {@code DROP INDEX [schema.]name} (PostgreSQL, Oracle, Db2, H2).
     *
     * @param index the validated index reference
     * @return the {@code DROP INDEX} SQL statement
     * @throws NullPointerException if {@code index} is {@code null}
     */
    default @Untainted String dropIndex(IndexRef index) {
        Objects.requireNonNull(index, "index");
        return index.schema() != null ? "DROP INDEX " + index.schema() + "." + index.name() : "DROP INDEX " + index.name();
    }

    /**
     * Whether string literals treat backslash ({@code \}) as an escape character by default
     * (MySQL and MariaDB unless {@code NO_BACKSLASH_ESCAPES} is enabled).
     *
     * @return {@code true} if the product escapes backslashes in string literals by default
     */
    default boolean escapesBackslashInStringLiterals() {
        return false;
    }

    /**
     * Emits the 1-based position expression (returning 0 when not found) to {@code sink}, invoking
     * {@code emitSought} and {@code emitWithin} in the target product's argument order.
     *
     * <p>Matches across all seven supported DBMSs for Basic Multilingual Plane
     * ({@code U+0000..U+FFFF}) characters. For supplementary characters (such as emoji), all six
     * server DBMSs count Unicode code points across {@code varcharType(...)}, {@code nvarcharType(...)},
     * literals, and bound {@code :named} parameters; H2 counts UTF-16 code units. Slice or locate
     * supplementary characters in the application layer using Java {@link String#codePoints()} when
     * targeting H2 as well.
     *
     * @param sink the SQL fragment sink
     * @param emitSought callback that emits the searched substring expression
     * @param emitWithin callback that emits the target string expression
     * @throws NullPointerException if any argument is {@code null}
     */
    default void emitPosition(SqlFragmentSink sink, Runnable emitSought, Runnable emitWithin) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitSought, "emitSought");
        Objects.requireNonNull(emitWithin, "emitWithin");
        sink.text("POSITION(");
        emitSought.run();
        sink.text(" IN ");
        emitWithin.run();
        sink.text(")");
    }

    /**
     * Emits a 1-based substring expression to {@code sink}.
     *
     * <p>Matches across all seven supported DBMSs for Basic Multilingual Plane
     * ({@code U+0000..U+FFFF}) characters. For supplementary characters (such as emoji), all six
     * server DBMSs count Unicode code points across {@code varcharType(...)}, {@code nvarcharType(...)},
     * literals, and bound {@code :named} parameters; H2 counts UTF-16 code units. Slice or locate
     * supplementary characters in the application layer using Java {@link String#codePoints()} when
     * targeting H2 as well.
     *
     * @param sink the SQL fragment sink
     * @param emitExpr callback that emits the source string expression
     * @param emitFrom callback that emits the 1-based start offset expression
     * @param emitLength callback that emits the character length expression
     * @throws NullPointerException if any argument is {@code null}
     */
    default void emitSubstring(SqlFragmentSink sink, Runnable emitExpr, Runnable emitFrom, Runnable emitLength) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        Objects.requireNonNull(emitFrom, "emitFrom");
        Objects.requireNonNull(emitLength, "emitLength");
        sink.text("SUBSTRING(");
        emitExpr.run();
        sink.text(" FROM ");
        emitFrom.run();
        sink.text(" FOR ");
        emitLength.run();
        sink.text(")");
    }

    /**
     * Emits a byte-length expression for a non-LOB character expression to {@code sink}.
     *
     * <p>This helper applies to non-LOB character expressions only: Oracle {@code LENGTHB} refuses
     * {@code CLOB} values with {@code ORA-22998}. Compute UTF-8 byte lengths for LOB values in the
     * application layer instead.
     *
     * @param sink the SQL fragment sink
     * @param emitExpr callback that emits the non-LOB character expression
     * @throws NullPointerException if any argument is {@code null}
     */
    default void emitOctetLength(SqlFragmentSink sink, Runnable emitExpr) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        sink.text("OCTET_LENGTH(");
        emitExpr.run();
        sink.text(")");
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
     * Optional query returning a single integer column ({@code 1} when backslash escapes are active
     * in string literals for the current session, {@code 0} when disabled). Empty for products that
     * do not treat backslash as an escape character in string literals.
     *
     * @return the session backslash-escape status query, or empty
     */
    default Optional<@Untainted String> sessionBackslashEscapesQuery() {
        return Optional.empty();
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
    Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, @Untainted long next);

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
     * A parameterized query (schema, table, as the catalog stores them) of what a statement that restates a column has to say again, one row for each column: 1 the column name, 2
     * the type as declared, 3 the character set and 4 the collation of a text, 5 the other words of the column ({@code ON UPDATE}, {@code INVISIBLE}, generated), 6 the comment as a
     * literal the session reads, 7 the condition of a check of that column alone, 8 the spatial reference system. A value that the column does not have is null. Empty where
     * {@link #setNotNull} does not restate the column.
     *
     * @return the catalog query, or empty
     */
    default Optional<@Untainted String> columnRestatementQuery() {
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

    /**
     * Whether a schema of the product is a database, which the URL names, so that it must be there before the first connection.
     *
     * @return {@code false} by default
     */
    default boolean schemaIsDatabase() {
        return false;
    }

    /**
     * The statement that removes a foreign key. ANSI: {@code ALTER TABLE t DROP CONSTRAINT k}.
     *
     * @param table the qualified table
     * @param key the name of the constraint
     * @return the statement
     */
    default @Untainted String dropForeignKey(@Untainted String table, @Untainted String key) {
        return "ALTER TABLE " + table + " DROP CONSTRAINT " + key;
    }

    /**
     * The statement that removes a table so that nothing of it, its constraints' names among them, is kept.
     *
     * @param table the qualified table
     * @return {@code DROP TABLE t} by default
     */
    default @Untainted String dropTableForGood(@Untainted String table) {
        return "DROP TABLE " + table;
    }

    /**
     * The statement that removes a schema with everything in it.
     *
     * @param schema the schema
     * @return the statement, or empty where the product's tables have to be removed one by one
     */
    default Optional<@Untainted String> dropSchemaWithContents(@Untainted String schema) {
        return Optional.empty();
    }

    /**
     * The statement that ends a database inside this JVM and drops what is in it.
     *
     * @return the statement, or empty for a product whose database is a server's
     */
    default Optional<@Untainted String> closeMemoryDatabase() {
        return Optional.empty();
    }

    /**
     * A query of one row about the current database: its character set ({@code NULL} where a database has only a collation) and its collation, which a database made beside it
     * is given.
     *
     * @return the query, or empty where the library does not make databases
     */
    default Optional<@Untainted String> databaseDefaultsQuery() {
        return Optional.empty();
    }

    /**
     * The statement that makes a database, run outside a transaction.
     *
     * @param name a plain name
     * @param characterSet a plain character set name, ignored where a database has only a collation
     * @param collation a plain collation name
     * @return the statement, or empty where the library does not make databases
     */
    default Optional<@Untainted String> createDatabase(@Untainted String name, @Untainted String characterSet, @Untainted String collation) {
        return Optional.empty();
    }

    /**
     * The statements that drop a database, also one that other sessions are connected to, run outside a transaction.
     *
     * @param name a plain name
     * @return the statements, in order; empty where the library does not make databases
     */
    default List<@Untainted String> dropDatabase(@Untainted String name) {
        return List.of();
    }

    /**
     * A query of one column, the names of the databases of the server that the session may see.
     *
     * @return the query, or empty where the library does not make databases
     */
    default Optional<@Untainted String> databaseNamesQuery() {
        return Optional.empty();
    }
}
