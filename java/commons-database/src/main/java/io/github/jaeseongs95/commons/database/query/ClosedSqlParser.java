// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.query.SqlAst.AggFunc;
import io.github.jaeseongs95.commons.database.query.SqlAst.Aggregate;
import io.github.jaeseongs95.commons.database.query.SqlAst.And;
import io.github.jaeseongs95.commons.database.query.SqlAst.ArithChain;
import io.github.jaeseongs95.commons.database.query.SqlAst.ArithOp;
import io.github.jaeseongs95.commons.database.query.SqlAst.ArithTerm;
import io.github.jaeseongs95.commons.database.query.SqlAst.Assignment;
import io.github.jaeseongs95.commons.database.query.SqlAst.Between;
import io.github.jaeseongs95.commons.database.query.SqlAst.BigintType;
import io.github.jaeseongs95.commons.database.query.SqlAst.BooleanLiteral;
import io.github.jaeseongs95.commons.database.query.SqlAst.CaseFunc;
import io.github.jaeseongs95.commons.database.query.SqlAst.CaseTransform;
import io.github.jaeseongs95.commons.database.query.SqlAst.CaseWhen;
import io.github.jaeseongs95.commons.database.query.SqlAst.Cast;
import io.github.jaeseongs95.commons.database.query.SqlAst.CastType;
import io.github.jaeseongs95.commons.database.query.SqlAst.Coalesce;
import io.github.jaeseongs95.commons.database.query.SqlAst.Column;
import io.github.jaeseongs95.commons.database.query.SqlAst.ColumnRef;
import io.github.jaeseongs95.commons.database.query.SqlAst.CompOp;
import io.github.jaeseongs95.commons.database.query.SqlAst.Comparison;
import io.github.jaeseongs95.commons.database.query.SqlAst.CreateIndex;
import io.github.jaeseongs95.commons.database.query.SqlAst.DateLiteral;
import io.github.jaeseongs95.commons.database.query.SqlAst.DateType;
import io.github.jaeseongs95.commons.database.query.SqlAst.DecimalType;
import io.github.jaeseongs95.commons.database.query.SqlAst.Delete;
import io.github.jaeseongs95.commons.database.query.SqlAst.DropIndex;
import io.github.jaeseongs95.commons.database.query.SqlAst.ExprItem;
import io.github.jaeseongs95.commons.database.query.SqlAst.Extract;
import io.github.jaeseongs95.commons.database.query.SqlAst.In;
import io.github.jaeseongs95.commons.database.query.SqlAst.Insert;
import io.github.jaeseongs95.commons.database.query.SqlAst.IntLiteral;
import io.github.jaeseongs95.commons.database.query.SqlAst.IntegerType;
import io.github.jaeseongs95.commons.database.query.SqlAst.IsNull;
import io.github.jaeseongs95.commons.database.query.SqlAst.Join;
import io.github.jaeseongs95.commons.database.query.SqlAst.JoinType;
import io.github.jaeseongs95.commons.database.query.SqlAst.Like;
import io.github.jaeseongs95.commons.database.query.SqlAst.Not;
import io.github.jaeseongs95.commons.database.query.SqlAst.NullLiteral;
import io.github.jaeseongs95.commons.database.query.SqlAst.NullOrder;
import io.github.jaeseongs95.commons.database.query.SqlAst.NumberLiteral;
import io.github.jaeseongs95.commons.database.query.SqlAst.OctetLength;
import io.github.jaeseongs95.commons.database.query.SqlAst.Or;
import io.github.jaeseongs95.commons.database.query.SqlAst.OrderItem;
import io.github.jaeseongs95.commons.database.query.SqlAst.Param;
import io.github.jaeseongs95.commons.database.query.SqlAst.ParamValue;
import io.github.jaeseongs95.commons.database.query.SqlAst.ParenPredicate;
import io.github.jaeseongs95.commons.database.query.SqlAst.ParenScalar;
import io.github.jaeseongs95.commons.database.query.SqlAst.Position;
import io.github.jaeseongs95.commons.database.query.SqlAst.Predicate;
import io.github.jaeseongs95.commons.database.query.SqlAst.QualifiedStarItem;
import io.github.jaeseongs95.commons.database.query.SqlAst.ScalarExpr;
import io.github.jaeseongs95.commons.database.query.SqlAst.Select;
import io.github.jaeseongs95.commons.database.query.SqlAst.SelectItem;
import io.github.jaeseongs95.commons.database.query.SqlAst.SelectUnion;
import io.github.jaeseongs95.commons.database.query.SqlAst.SmallintType;
import io.github.jaeseongs95.commons.database.query.SqlAst.StarItem;
import io.github.jaeseongs95.commons.database.query.SqlAst.Statement;
import io.github.jaeseongs95.commons.database.query.SqlAst.StringLiteral;
import io.github.jaeseongs95.commons.database.query.SqlAst.Substring;
import io.github.jaeseongs95.commons.database.query.SqlAst.TableRef;
import io.github.jaeseongs95.commons.database.query.SqlAst.TimestampLiteral;
import io.github.jaeseongs95.commons.database.query.SqlAst.TimestampType;
import io.github.jaeseongs95.commons.database.query.SqlAst.UnaryMinus;
import io.github.jaeseongs95.commons.database.query.SqlAst.Update;
import io.github.jaeseongs95.commons.database.query.SqlAst.ValueOrParam;
import io.github.jaeseongs95.commons.database.query.SqlAst.VarcharType;
import io.github.jaeseongs95.commons.database.query.SqlAst.WhenClause;
import io.github.jaeseongs95.commons.database.query.SqlToken.Kind;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/**
 * Recursive-descent parser and semantic validator for the closed ANSI SQL grammar. Enforces a
 * maximum nesting depth, strict separation of predicates and scalar expressions, single-table DML,
 * index DDL schema rules, mandatory {@code LIKE ... ESCAPE}, and portable function/pagination
 * constraints without echoing raw SQL input in exception messages.
 */
final class ClosedSqlParser {
    private static final int MAX_NESTING_DEPTH = 64;
    private static final Set<String> DISALLOWED_IDENTIFIERS = Set.of(
            "_ROWID_", "ACCESSIBLE", "ADD", "ADMIN", "ALTER", "ANALYSE", "ANALYZE", "ANY",
            "ARRAY", "ASENSITIVE", "ASYMMETRIC", "AUTHORIZATION", "BACKUP", "BEFORE", "BEGIN", "BINARY",
            "BLOB", "BOTH", "BREAK", "BROWSE", "BULK", "CALL", "CASCADE", "CHANGE",
            "CHAR", "CHARACTER", "CHECK", "CHECKPOINT", "CLOB", "CLOSE", "CLUSTER", "CLUSTERED",
            "COLLATE", "COLLATION", "COLUMN", "COMMIT", "COMPRESS", "COMPUTE", "CONCURRENTLY", "CONDITION",
            "CONNECT", "CONNECT_BY_ISCYCLE", "CONNECT_BY_ISLEAF", "CONNECT_BY_ROOT", "CONSTRAINT", "CONTAINS", "CONTAINSTABLE", "CONTINUE",
            "CONVERT", "CROSS", "CUBE", "CUME_DIST", "CURRENT", "CURRENT_CATALOG", "CURRENT_DATE", "CURRENT_PATH",
            "CURRENT_ROLE", "CURRENT_SCHEMA", "CURRENT_TIME", "CURRENT_TIMESTAMP", "CURRENT_USER", "CURRVAL", "CURSOR", "DATABASE",
            "DATABASES", "DATAFILE", "DAY_HOUR", "DAY_MICROSECOND", "DAY_MINUTE", "DAY_SECOND", "DBCC", "DBTIMEZONE",
            "DEALLOCATE", "DEC", "DECLARE", "DEFAULT", "DEFERRABLE", "DEFERRED", "DELAYED", "DELETE_DOMAIN_ID",
            "DENSE_RANK", "DENY", "DESCRIBE", "DETERMINISTIC", "DISK", "DISTINCTROW", "DISTRIBUTED", "DIV",
            "DO", "DO_DOMAIN_IDS", "DOUBLE", "DUAL", "DUMP", "EACH", "ELSEIF", "EMPTY",
            "ENCLOSED", "ERRLVL", "ESCAPED", "EXCEPT", "EXCLUSIVE", "EXEC", "EXECUTE", "EXISTS",
            "EXIT", "EXPLAIN", "EXTERNAL", "FILE", "FILLFACTOR", "FILTER", "FIRST_VALUE", "FLOAT",
            "FLOAT4", "FLOAT8", "FOLLOWING", "FORCE", "FOREIGN", "FREE", "FREETEXT", "FREETEXTTABLE",
            "FREEZE", "FULL", "FULLTEXT", "FUNCTION", "GENERATED", "GET", "GLOBAL", "GOTO",
            "GRANT", "GROUPING", "GROUPS", "HELP", "HIGH_PRIORITY", "HOLD", "HOLDLOCK", "HOUR_MICROSECOND",
            "HOUR_MINUTE", "HOUR_SECOND", "IDENTIFIED", "IDENTITY", "IDENTITY_INSERT", "IDENTITYCOL", "IF", "IGNORE",
            "IGNORE_DOMAIN_IDS", "ILIKE", "IMMEDIATE", "INCREMENT", "INDICATOR", "INFILE", "INITIAL", "INITIALLY",
            "INOUT", "INSENSITIVE", "INT", "INT1", "INT2", "INT3", "INT4", "INT8",
            "INTERSECT", "INTERVAL", "IO_AFTER_GTIDS", "IO_BEFORE_GTIDS", "IPC", "ISNULL", "ISOLATION", "ITERATE",
            "JSON_TABLE", "KEY", "KEYS", "KILL", "LAG", "LAST_VALUE", "LATERAL", "LEAD",
            "LEADING", "LEAVE", "LEVEL", "LIMIT", "LINEAR", "LINENO", "LINES", "LOAD",
            "LOCALTIME", "LOCALTIMESTAMP", "LOCK", "LONG", "LONGBLOB", "LONGTEXT", "LOOP", "LOW_PRIORITY",
            "MASTER_DEMOTE_TO_REPLICA", "MASTER_DEMOTE_TO_SLAVE", "MATCH", "MAXVALUE", "MEDIUMBLOB", "MEDIUMINT", "MEDIUMTEXT", "MEMBER",
            "MERGE", "MIDDLEINT", "MIGRATE", "MINUS", "MINUTE_MICROSECOND", "MINUTE_SECOND", "MOD", "MODE",
            "MODIFIES", "MODIFY", "NATIONAL", "NATURAL", "NCHAR", "NCLOB", "NEXTVAL", "NO",
            "NO_WRITE_TO_BINLOG", "NOCHECK", "NOCOMPRESS", "NONCLUSTERED", "NOTNULL", "NOWAIT", "NTH_VALUE", "NTILE",
            "NULLIF", "NUMBER", "NUMERIC", "NVARCHAR", "OF", "OFF", "OFFSETS", "OPEN",
            "OPENDATASOURCE", "OPENQUERY", "OPENROWSET", "OPENXML", "OPTIMIZE", "OPTIMIZER_COSTS", "OPTION", "OPTIONALLY",
            "ORA_ROWSCN", "OUT", "OUTER", "OUTFILE", "OVER", "OVERLAPS", "PAGE_CHECKSUM", "PARSE_VCOL_EXPR",
            "PARTITION", "PCTFREE", "PERCENT", "PERCENT_RANK", "PIVOT", "PLACING", "PLAN", "PORTION",
            "PRECEDING", "PRECISION", "PRIMARY", "PRINT", "PRIOR", "PRIVILEGES", "PROC", "PROCEDURE",
            "PUBLIC", "PURGE", "QUALIFY", "RAISE", "RAISERROR", "RANGE", "RANK", "RAW",
            "READ", "READ_ONLY", "READ_WRITE", "READS", "READTEXT", "REAL", "RECONFIGURE", "RECURSIVE",
            "REF", "REF_SYSTEM_ID", "REFERENCES", "REGEXP", "RELEASE", "RENAME", "REPEAT", "REPLACE",
            "REPLICATION", "REQUIRE", "RESIGNAL", "RESOURCE", "RESTORE", "RESTRICT", "RETURN", "RETURNING",
            "REVERT", "REVOKE", "RIGHT", "RLIKE", "ROLLBACK", "ROLLUP", "ROW", "ROW_NUMBER",
            "ROWCOUNT", "ROWGUIDCOL", "ROWID", "ROWNUM", "RULE", "SAVE", "SAVEPOINT", "SCHEMA",
            "SCHEMAS", "SEARCH", "SECOND", "SECOND_MICROSECOND", "SECURITYAUDIT", "SEMANTICKEYPHRASETABLE", "SEMANTICSIMILARITYDETAILSTABLE", "SEMANTICSIMILARITYTABLE",
            "SENSITIVE", "SEPARATOR", "SEQUENCE", "SESSION_USER", "SESSIONTIMEZONE", "SETUSER", "SHARE", "SHOW",
            "SHUTDOWN", "SIGNAL", "SIMILAR", "SIZE", "SOME", "SPATIAL", "SPECIFIC", "SQL",
            "SQL_AFTER_GTIDS", "SQL_BEFORE_GTIDS", "SQL_BIG_RESULT", "SQL_CALC_FOUND_ROWS", "SQL_SMALL_RESULT", "SQLCODE", "SQLERROR", "SQLEXCEPTION",
            "SQLSTATE", "SQLWARNING", "SSL", "START", "STARTING", "STATIC", "STATISTICS", "STATS_AUTO_RECALC",
            "STATS_PERSISTENT", "STATS_SAMPLE_PAGES", "STORED", "STRAIGHT_JOIN", "SYMMETRIC", "SYNONYM", "SYSDATE", "SYSTEM",
            "SYSTEM_USER", "SYSTIMESTAMP", "TABLE", "TABLESAMPLE", "TERMINATED", "TEXTSIZE", "TIME", "TINYBLOB",
            "TINYINT", "TINYTEXT", "TO", "TOP", "TRAILING", "TRAN", "TRANSACTION", "TREAT",
            "TRIGGER", "TRUNCATE", "TRY_CONVERT", "TSEQUAL", "UESCAPE", "UID", "UNBOUNDED", "UNDO",
            "UNKNOWN", "UNLOCK", "UNPIVOT", "UNSIGNED", "UPDATETEXT", "UROWID", "USAGE", "USE",
            "USER", "USING", "UTC_DATE", "UTC_TIME", "UTC_TIMESTAMP", "VALIDATE", "VALUE", "VARBINARY",
            "VARCHAR2", "VARCHARACTER", "VARIADIC", "VARYING", "VECTOR", "VERBOSE", "VIEW", "VIRTUAL",
            "WAITFOR", "WHENEVER", "WHILE", "WINDOW", "WITH", "WITHOUT", "WRITE", "WRITETEXT",
            "XA", "XOR", "YEAR_MONTH", "ZEROFILL");

    private final List<SqlToken> tokens;
    private int pos;
    private int depth;

    private ClosedSqlParser(List<SqlToken> tokens) {
        this.tokens = tokens;
    }

    static Statement parse(List<SqlToken> tokens) {
        ClosedSqlParser parser = new ClosedSqlParser(tokens);
        Statement statement = parser.parseStatement();
        parser.expect(Kind.EOF, "Expected end of SQL statement");
        return statement;
    }

    private Statement parseStatement() {
        return switch (peek().kind()) {
            case SELECT -> parseSelectUnion();
            case INSERT -> parseInsert();
            case UPDATE -> parseUpdate();
            case DELETE -> parseDelete();
            case CREATE -> parseCreateIndex();
            case DROP -> parseDropIndex();
            case EOF -> throw new IllegalArgumentException("SQL statement must not be empty.");
            default -> throw unexpected("Unexpected statement start");
        };
    }

    // ---- DDL ----

    private CreateIndex parseCreateIndex() {
        expect(Kind.CREATE, "Expected CREATE");
        boolean unique = match(Kind.UNIQUE);
        expect(Kind.INDEX, "Expected INDEX");
        QualifiedName indexName = parseQualifiedName();
        expect(Kind.ON, "Expected ON");
        QualifiedName tableName = parseQualifiedName();
        @Untainted String schema = resolveIndexSchema(indexName.schema(), tableName.schema());
        expect(Kind.LPAREN, "Expected '('");
        List<DdlSyntax.IndexColumn> columns = new ArrayList<>();
        do {
            @Untainted String col = expectIdentifier();
            DdlSyntax.SortDirection direction;
            if (match(Kind.DESC)) {
                direction = DdlSyntax.SortDirection.DESC;
            } else {
                match(Kind.ASC);
                direction = DdlSyntax.SortDirection.ASC;
            }
            columns.add(new DdlSyntax.IndexColumn(col, direction));
        } while (match(Kind.COMMA));
        expect(Kind.RPAREN, "Expected ')'");
        return new CreateIndex(new DdlSyntax.IndexDefinition(schema, tableName.name(), indexName.name(), columns, unique));
    }

    private DropIndex parseDropIndex() {
        expect(Kind.DROP, "Expected DROP");
        expect(Kind.INDEX, "Expected INDEX");
        QualifiedName indexName = parseQualifiedName();
        expect(Kind.ON, "Expected ON");
        QualifiedName tableName = parseQualifiedName();
        @Untainted String schema = resolveIndexSchema(indexName.schema(), tableName.schema());
        return new DropIndex(new DdlSyntax.IndexRef(schema, tableName.name(), indexName.name()));
    }

    private static @Nullable @Untainted String resolveIndexSchema(
            @Nullable @Untainted String indexSchema,
            @Nullable @Untainted String tableSchema) {
        if (indexSchema != null && tableSchema != null) {
            if (!indexSchema.toUpperCase(Locale.ROOT).equals(tableSchema.toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Index schema and table schema must match.");
            }
            return tableSchema;
        }
        if (indexSchema != null) {
            throw new IllegalArgumentException("Index schema requires matching table schema.");
        }
        return tableSchema;
    }

    // ---- DQL ----

    private SelectUnion parseSelectUnion() {
        List<Select> branches = new ArrayList<>();
        branches.add(parseSelect());
        while (match(Kind.UNION)) {
            expect(Kind.ALL, "Only UNION ALL is supported");
            branches.add(parseSelect());
        }

        List<OrderItem> orderBy = List.of();
        if (match(Kind.ORDER)) {
            expect(Kind.BY, "Expected BY after ORDER");
            orderBy = parseOrderByList();
        }

        ValueOrParam offset = null;
        if (match(Kind.OFFSET)) {
            offset = parsePaginationValue();
            expect(Kind.ROWS, "Expected ROWS after OFFSET value");
        }

        ValueOrParam limit = null;
        if (match(Kind.FETCH)) {
            expect(Kind.FIRST, "Only FETCH FIRST is supported");
            limit = parsePaginationValue();
            expect(Kind.ROWS, "Expected ROWS in FETCH clause");
            expect(Kind.ONLY, "Expected ONLY in FETCH clause");
        }

        boolean forUpdate = false;
        if (match(Kind.FOR)) {
            expect(Kind.UPDATE, "Only FOR UPDATE is supported");
            forUpdate = true;
        }

        validateSelectUnion(branches, orderBy, offset, limit, forUpdate);
        return new SelectUnion(branches, orderBy, offset, limit, forUpdate);
    }

    private Select parseSelect() {
        expect(Kind.SELECT, "Expected SELECT");
        boolean distinct = match(Kind.DISTINCT);
        List<SelectItem> projection = parseProjection();

        TableRef from = null;
        List<Join> joins = new ArrayList<>();
        if (match(Kind.FROM)) {
            from = parseTableRef(true);
            while (isJoinStart(peek().kind())) {
                joins.add(parseJoin());
            }
        }

        Predicate where = null;
        if (match(Kind.WHERE)) {
            where = parsePredicate();
        }

        List<ColumnRef> groupBy = List.of();
        if (match(Kind.GROUP)) {
            expect(Kind.BY, "Expected BY after GROUP");
            groupBy = parseGroupByList();
        }

        Predicate having = null;
        if (match(Kind.HAVING)) {
            having = parsePredicate();
        }

        return new Select(distinct, projection, from, joins, where, groupBy, having);
    }

    private List<SelectItem> parseProjection() {
        List<SelectItem> items = new ArrayList<>();
        do {
            items.add(parseSelectItem());
        } while (match(Kind.COMMA));
        return items;
    }

    private SelectItem parseSelectItem() {
        if (match(Kind.STAR)) {
            return new StarItem();
        }
        if (isIdentifierToken(peek().kind()) && peekAt(1).kind() == Kind.DOT && peekAt(2).kind() == Kind.STAR) {
            @Untainted String qualifier = expectIdentifier();
            advance(); // DOT
            advance(); // STAR
            return new QualifiedStarItem(qualifier);
        }
        ScalarExpr expr = parseScalarExpr();
        @Untainted String alias = null;
        if (match(Kind.AS)) {
            alias = expectIdentifier();
        }
        return new ExprItem(expr, alias);
    }

    private boolean isJoinStart(Kind kind) {
        return kind == Kind.JOIN || kind == Kind.INNER || kind == Kind.LEFT;
    }

    private Join parseJoin() {
        JoinType type;
        if (match(Kind.INNER)) {
            expect(Kind.JOIN, "Expected JOIN after INNER");
            type = JoinType.INNER;
        } else if (match(Kind.LEFT)) {
            expect(Kind.JOIN, "Expected JOIN after LEFT");
            type = JoinType.LEFT;
        } else {
            expect(Kind.JOIN, "Expected JOIN");
            type = JoinType.INNER;
        }
        TableRef table = parseTableRef(true);
        expect(Kind.ON, "Expected ON after JOIN table");
        Predicate on = parsePredicate();
        return new Join(type, table, on);
    }

    private List<ColumnRef> parseGroupByList() {
        List<ColumnRef> columns = new ArrayList<>();
        do {
            columns.add(parseColumnRef());
        } while (match(Kind.COMMA));
        return columns;
    }

    private List<OrderItem> parseOrderByList() {
        List<OrderItem> items = new ArrayList<>();
        do {
            ScalarExpr expr = parseScalarExpr();
            DdlSyntax.SortDirection direction;
            if (match(Kind.DESC)) {
                direction = DdlSyntax.SortDirection.DESC;
            } else {
                match(Kind.ASC);
                direction = DdlSyntax.SortDirection.ASC;
            }
            NullOrder nullOrder = null;
            if (match(Kind.NULLS)) {
                if (match(Kind.FIRST)) {
                    nullOrder = NullOrder.FIRST;
                } else if (match(Kind.LAST)) {
                    nullOrder = NullOrder.LAST;
                } else {
                    throw unexpected("Expected FIRST or LAST after NULLS");
                }
            }
            items.add(new OrderItem(expr, direction, nullOrder));
        } while (match(Kind.COMMA));
        return items;
    }

    private ValueOrParam parsePaginationValue() {
        if (peek().kind() == Kind.PARAM) {
            SqlToken token = advance();
            return new ParamValue(token.text());
        }
        if (peek().kind() == Kind.NUMBER) {
            SqlToken token = advance();
            long value = parseNonNegativeLong(token.text(), "Invalid pagination integer literal.");
            return new IntLiteral(value);
        }
        throw unexpected("Expected non-negative integer or named parameter");
    }

    private static void validateSelectUnion(
            List<Select> branches,
            List<OrderItem> orderBy,
            @Nullable ValueOrParam offset,
            @Nullable ValueOrParam limit,
            boolean forUpdate) {
        if ((offset != null || limit != null) && orderBy.isEmpty()) {
            throw new IllegalArgumentException("OFFSET/FETCH requires ORDER BY.");
        }
        if (limit instanceof IntLiteral(long value) && value < 1) {
            throw new IllegalArgumentException("FETCH FIRST row count must be at least 1.");
        }
        boolean isUnion = branches.size() > 1;
        if (isUnion) {
            Integer expectedWidth = null;
            for (Select branch : branches) {
                if (branch.from() == null) {
                    throw new IllegalArgumentException("UNION ALL branches require a FROM clause.");
                }
                boolean hasWildcard = branch.projection().stream().anyMatch(item -> !(item instanceof ExprItem));
                if (!hasWildcard) {
                    int width = branch.projection().size();
                    if (expectedWidth == null) {
                        expectedWidth = width;
                    } else if (expectedWidth != width) {
                        throw new IllegalArgumentException("UNION ALL branches must project the same number of columns.");
                    }
                }
            }
            for (OrderItem item : orderBy) {
                if (!(item.expr() instanceof Column(ColumnRef ref)) || ref.qualifier() != null) {
                    throw new IllegalArgumentException("UNION ALL ORDER BY allows only unqualified column names.");
                }
                if (item.nullOrder() != null) {
                    throw new IllegalArgumentException("NULLS ordering is not allowed with UNION ALL.");
                }
            }
            if (forUpdate) {
                throw new IllegalArgumentException("FOR UPDATE is not allowed with UNION ALL.");
            }
            return;
        }

        Select single = branches.getFirst();
        if (single.from() == null) {
            if (single.distinct()
                    || single.where() != null
                    || !single.groupBy().isEmpty()
                    || single.having() != null
                    || forUpdate
                    || !orderBy.isEmpty()) {
                throw new IllegalArgumentException("Scalar SELECT without FROM cannot include table clauses.");
            }
            for (SelectItem item : single.projection()) {
                if (!(item instanceof ExprItem exprItem)) {
                    throw new IllegalArgumentException("Wildcard projection requires a FROM clause.");
                }
                if (containsColumn(exprItem.expr())) {
                    throw new IllegalArgumentException("Column references require a FROM clause.");
                }
                if (containsAggregate(exprItem.expr())) {
                    throw new IllegalArgumentException("Aggregate functions require a FROM clause.");
                }
            }
        }

        if (forUpdate) {
            boolean hasAggregate = single.projection().stream().anyMatch(item ->
                    item instanceof ExprItem exprItem && containsAggregate(exprItem.expr()))
                    || orderBy.stream().anyMatch(item -> containsAggregate(item.expr()));
            if (single.distinct()
                    || hasAggregate
                    || !single.joins().isEmpty()
                    || !single.groupBy().isEmpty()
                    || single.having() != null
                    || offset != null
                    || limit != null) {
                throw new IllegalArgumentException("FOR UPDATE is only allowed on simple single-table SELECT.");
            }
        }

        for (OrderItem item : orderBy) {
            if (item.nullOrder() == null) {
                continue;
            }
            if (single.distinct()) {
                throw new IllegalArgumentException("NULLS ordering is not allowed with SELECT DISTINCT.");
            }
            if (!(item.expr() instanceof Column(ColumnRef ref))) {
                throw new IllegalArgumentException("NULLS ordering requires a simple column reference.");
            }
            if (ref.qualifier() == null) {
                if (!single.joins().isEmpty()) {
                    throw new IllegalArgumentException("NULLS ordering on JOIN queries requires a table-qualified column reference.");
                }
                rejectAliasedNullsOrder(single.projection(), ref.column());
            }
        }
    }

    private static void rejectAliasedNullsOrder(List<SelectItem> projection, String orderColumn) {
        String target = orderColumn.toUpperCase(Locale.ROOT);
        for (SelectItem item : projection) {
            if (item instanceof ExprItem(ScalarExpr expr, String alias)
                    && alias != null
                    && alias.toUpperCase(Locale.ROOT).equals(target)) {
                boolean sameColumn = expr instanceof Column(ColumnRef col)
                        && col.column().toUpperCase(Locale.ROOT).equals(target);
                if (!sameColumn) {
                    throw new IllegalArgumentException("NULLS ordering cannot reference a renamed or computed SELECT alias.");
                }
            }
        }
    }

    private static boolean containsColumn(ScalarExpr expr) {
        return switch (expr) {
            case Column _ -> true;
            case Param _, StringLiteral _, NumberLiteral _, BooleanLiteral _, NullLiteral _, DateLiteral _, TimestampLiteral _ -> false;
            case UnaryMinus(ScalarExpr operand) -> containsColumn(operand);
            case ArithChain(ScalarExpr first, List<ArithTerm> rest) ->
                    containsColumn(first) || rest.stream().anyMatch(term -> containsColumn(term.operand()));
            case Aggregate(_, _, _, ScalarExpr arg) -> arg != null && containsColumn(arg);
            case Coalesce(List<ScalarExpr> args) -> args.stream().anyMatch(ClosedSqlParser::containsColumn);
            case CaseTransform(_, ScalarExpr arg) -> containsColumn(arg);
            case OctetLength(ScalarExpr arg) -> containsColumn(arg);
            case Substring(ScalarExpr e, ScalarExpr from, ScalarExpr len) ->
                    containsColumn(e) || containsColumn(from) || containsColumn(len);
            case Position(ScalarExpr sought, ScalarExpr within) ->
                    containsColumn(sought) || containsColumn(within);
            case Extract(_, ScalarExpr arg) -> containsColumn(arg);
            case Cast(ScalarExpr e, _) -> containsColumn(e);
            case CaseWhen(List<WhenClause> whens, ScalarExpr elseExpr) ->
                    whens.stream().anyMatch(w -> containsColumn(w.condition()) || containsColumn(w.result()))
                            || (elseExpr != null && containsColumn(elseExpr));
            case ParenScalar(ScalarExpr inner) -> containsColumn(inner);
        };
    }

    private static boolean containsColumn(Predicate pred) {
        return switch (pred) {
            case And(List<Predicate> terms) -> terms.stream().anyMatch(ClosedSqlParser::containsColumn);
            case Or(List<Predicate> terms) -> terms.stream().anyMatch(ClosedSqlParser::containsColumn);
            case Not(Predicate op) -> containsColumn(op);
            case Comparison(ScalarExpr l, _, ScalarExpr r) -> containsColumn(l) || containsColumn(r);
            case IsNull(ScalarExpr e, _) -> containsColumn(e);
            case In(ScalarExpr e, List<ScalarExpr> vals, _) ->
                    containsColumn(e) || vals.stream().anyMatch(ClosedSqlParser::containsColumn);
            case Between(ScalarExpr e, ScalarExpr low, ScalarExpr high, _) ->
                    containsColumn(e) || containsColumn(low) || containsColumn(high);
            case Like(ScalarExpr e, ScalarExpr pat, _, _) -> containsColumn(e) || containsColumn(pat);
            case ParenPredicate(Predicate inner) -> containsColumn(inner);
        };
    }

    private static boolean containsAggregate(ScalarExpr expr) {
        return switch (expr) {
            case Aggregate _ -> true;
            case Column _, Param _, StringLiteral _, NumberLiteral _, BooleanLiteral _, NullLiteral _, DateLiteral _, TimestampLiteral _ -> false;
            case UnaryMinus(ScalarExpr operand) -> containsAggregate(operand);
            case ArithChain(ScalarExpr first, List<ArithTerm> rest) ->
                    containsAggregate(first) || rest.stream().anyMatch(term -> containsAggregate(term.operand()));
            case Coalesce(List<ScalarExpr> args) -> args.stream().anyMatch(ClosedSqlParser::containsAggregate);
            case CaseTransform(_, ScalarExpr arg) -> containsAggregate(arg);
            case OctetLength(ScalarExpr arg) -> containsAggregate(arg);
            case Substring(ScalarExpr e, ScalarExpr from, ScalarExpr len) ->
                    containsAggregate(e) || containsAggregate(from) || containsAggregate(len);
            case Position(ScalarExpr sought, ScalarExpr within) ->
                    containsAggregate(sought) || containsAggregate(within);
            case Extract(_, ScalarExpr arg) -> containsAggregate(arg);
            case Cast(ScalarExpr e, _) -> containsAggregate(e);
            case CaseWhen(List<WhenClause> whens, ScalarExpr elseExpr) ->
                    whens.stream().anyMatch(w -> containsAggregate(w.condition()) || containsAggregate(w.result()))
                            || (elseExpr != null && containsAggregate(elseExpr));
            case ParenScalar(ScalarExpr inner) -> containsAggregate(inner);
        };
    }

    private static boolean containsAggregate(Predicate pred) {
        return switch (pred) {
            case And(List<Predicate> terms) -> terms.stream().anyMatch(ClosedSqlParser::containsAggregate);
            case Or(List<Predicate> terms) -> terms.stream().anyMatch(ClosedSqlParser::containsAggregate);
            case Not(Predicate op) -> containsAggregate(op);
            case Comparison(ScalarExpr l, _, ScalarExpr r) -> containsAggregate(l) || containsAggregate(r);
            case IsNull(ScalarExpr e, _) -> containsAggregate(e);
            case In(ScalarExpr e, List<ScalarExpr> vals, _) ->
                    containsAggregate(e) || vals.stream().anyMatch(ClosedSqlParser::containsAggregate);
            case Between(ScalarExpr e, ScalarExpr low, ScalarExpr high, _) ->
                    containsAggregate(e) || containsAggregate(low) || containsAggregate(high);
            case Like(ScalarExpr e, ScalarExpr pat, _, _) -> containsAggregate(e) || containsAggregate(pat);
            case ParenPredicate(Predicate inner) -> containsAggregate(inner);
        };
    }

    // ---- DML ----

    private Insert parseInsert() {
        expect(Kind.INSERT, "Expected INSERT");
        expect(Kind.INTO, "Expected INTO after INSERT");
        TableRef table = parseTableRef(false);
        expect(Kind.LPAREN, "Expected '(' for column list");
        List<@Untainted String> columns = new ArrayList<>();
        do {
            columns.add(expectIdentifier());
        } while (match(Kind.COMMA));
        expect(Kind.RPAREN, "Expected ')' after column list");
        expect(Kind.VALUES, "Expected VALUES");
        expect(Kind.LPAREN, "Expected '(' for VALUES list");
        List<ScalarExpr> values = new ArrayList<>();
        do {
            values.add(parseScalarExpr());
        } while (match(Kind.COMMA));
        expect(Kind.RPAREN, "Expected ')' after VALUES list");
        if (columns.size() != values.size()) {
            throw new IllegalArgumentException("INSERT column count must match VALUES count.");
        }
        return new Insert(table, columns, values);
    }

    private Update parseUpdate() {
        expect(Kind.UPDATE, "Expected UPDATE");
        TableRef table = parseTableRef(false);
        expect(Kind.SET, "Expected SET");
        List<Assignment> assignments = new ArrayList<>();
        do {
            @Untainted String col = expectIdentifier();
            expect(Kind.EQ, "Expected '=' in SET clause");
            ScalarExpr value = parseScalarExpr();
            assignments.add(new Assignment(col, value));
        } while (match(Kind.COMMA));
        Predicate where = null;
        if (match(Kind.WHERE)) {
            where = parsePredicate();
        }
        return new Update(table, assignments, where);
    }

    private Delete parseDelete() {
        expect(Kind.DELETE, "Expected DELETE");
        expect(Kind.FROM, "Expected FROM after DELETE");
        TableRef table = parseTableRef(false);
        Predicate where = null;
        if (match(Kind.WHERE)) {
            where = parsePredicate();
        }
        return new Delete(table, where);
    }

    // ---- Names ----

    private record QualifiedName(@Nullable @Untainted String schema, @Untainted String name) {
    }

    private QualifiedName parseQualifiedName() {
        @Untainted String first = expectIdentifier();
        if (match(Kind.DOT)) {
            @Untainted String second = expectIdentifier();
            return new QualifiedName(first, second);
        }
        return new QualifiedName(null, first);
    }

    private TableRef parseTableRef(boolean allowAlias) {
        QualifiedName name = parseQualifiedName();
        @Untainted String alias = null;
        if (allowAlias) {
            if (match(Kind.AS)) {
                alias = expectIdentifier();
            } else if (isIdentifierToken(peek().kind())) {
                alias = expectIdentifier();
            }
        }
        return new TableRef(name.schema(), name.name(), alias);
    }

    private ColumnRef parseColumnRef() {
        @Untainted String first = expectIdentifier();
        if (match(Kind.DOT)) {
            @Untainted String second = expectIdentifier();
            return new ColumnRef(first, second);
        }
        return new ColumnRef(null, first);
    }

    // ---- Predicates & Scalar Expressions (single-pass O(n) disambiguation) ----

    private Predicate parsePredicate() {
        enterDepth();
        try {
            Object result = parseOrNode();
            if (result instanceof Predicate predicate) {
                return predicate;
            }
            throw unexpected("Expected predicate operator");
        } finally {
            exitDepth();
        }
    }

    private Object parseOrNode() {
        Object first = parseAndNode();
        if (!match(Kind.OR)) {
            return first;
        }
        List<Predicate> terms = new ArrayList<>();
        terms.add(requirePredicate(first));
        do {
            terms.add(requirePredicate(parseAndNode()));
        } while (match(Kind.OR));
        return new Or(terms);
    }

    private Object parseAndNode() {
        Object first = parseNotNode();
        if (!match(Kind.AND)) {
            return first;
        }
        List<Predicate> terms = new ArrayList<>();
        terms.add(requirePredicate(first));
        do {
            terms.add(requirePredicate(parseNotNode()));
        } while (match(Kind.AND));
        return new And(terms);
    }

    private Object parseNotNode() {
        if (match(Kind.NOT)) {
            enterDepth();
            try {
                return new Not(requirePredicate(parseNotNode()));
            } finally {
                exitDepth();
            }
        }
        return parsePrimaryPredOrScalar();
    }

    private Object parsePrimaryPredOrScalar() {
        enterDepth();
        try {
            if (match(Kind.LPAREN)) {
                Object inner = parseOrNode();
                expect(Kind.RPAREN, "Expected ')'");
                if (inner instanceof Predicate pred) {
                    return new ParenPredicate(pred);
                }
                ScalarExpr wrapped = new ParenScalar((ScalarExpr) inner);
                ScalarExpr extended = finishArithmetic(wrapped);
                return maybeFinishPredicate(extended);
            }
            ScalarExpr lhs = parseScalarExprNoDepth();
            return maybeFinishPredicate(lhs);
        } finally {
            exitDepth();
        }
    }

    private Predicate requirePredicate(Object node) {
        if (node instanceof Predicate predicate) {
            return predicate;
        }
        throw unexpected("Expected predicate expression");
    }

    private Object maybeFinishPredicate(ScalarExpr lhs) {
        CompOp compOp = matchCompOp();
        if (compOp != null) {
            ScalarExpr rhs = parseScalarExpr();
            return new Comparison(lhs, compOp, rhs);
        }
        if (match(Kind.IS)) {
            boolean negated = match(Kind.NOT);
            expect(Kind.NULL, "Only IS [NOT] NULL is supported");
            return new IsNull(lhs, negated);
        }
        boolean negated = false;
        if (peek().kind() == Kind.NOT && isNegatablePredicateOp(peekAt(1).kind())) {
            advance(); // NOT
            negated = true;
        }
        if (match(Kind.IN)) {
            return parseInPredicate(lhs, negated);
        }
        if (match(Kind.BETWEEN)) {
            ScalarExpr low = parseScalarExpr();
            expect(Kind.AND, "Expected AND in BETWEEN predicate");
            ScalarExpr high = parseScalarExpr();
            return new Between(lhs, low, high, negated);
        }
        if (match(Kind.LIKE)) {
            ScalarExpr pattern = parseScalarExpr();
            expect(Kind.ESCAPE, "LIKE requires an explicit ESCAPE clause");
            ScalarExpr escapeExpr = parseScalarExpr();
            char escapeChar = validateEscapeLiteral(escapeExpr);
            return new Like(lhs, pattern, escapeChar, negated);
        }
        if (negated) {
            throw unexpected("Expected IN, BETWEEN, or LIKE after NOT");
        }
        return lhs;
    }

    private static boolean isNegatablePredicateOp(Kind kind) {
        return kind == Kind.IN || kind == Kind.BETWEEN || kind == Kind.LIKE;
    }

    private @Nullable CompOp matchCompOp() {
        CompOp op = switch (peek().kind()) {
            case EQ -> CompOp.EQ;
            case NEQ -> CompOp.NEQ;
            case LT -> CompOp.LT;
            case LTE -> CompOp.LTE;
            case GT -> CompOp.GT;
            case GTE -> CompOp.GTE;
            default -> null;
        };
        if (op != null) {
            advance();
        }
        return op;
    }

    private In parseInPredicate(ScalarExpr lhs, boolean negated) {
        expect(Kind.LPAREN, "Expected '(' after IN");
        if (peek().kind() == Kind.RPAREN) {
            throw unexpected("IN list must not be empty");
        }
        if (peek().kind() == Kind.SELECT) {
            throw unexpected("Subqueries are not allowed in IN list");
        }
        List<ScalarExpr> values = new ArrayList<>();
        do {
            values.add(parseScalarExpr());
        } while (match(Kind.COMMA));
        expect(Kind.RPAREN, "Expected ')' after IN list");
        return new In(lhs, values, negated);
    }

    private static char validateEscapeLiteral(ScalarExpr escapeExpr) {
        ScalarExpr unwrapped = unwrapParens(escapeExpr);
        if (!(unwrapped instanceof StringLiteral(String value)) || value.length() != 1) {
            throw new IllegalArgumentException("LIKE ESCAPE must be a single-character string literal.");
        }
        char ch = value.charAt(0);
        if (ch == '\\') {
            throw new IllegalArgumentException("Backslash is not allowed as a LIKE ESCAPE character.");
        }
        return ch;
    }

    // ---- Scalar Expressions ----

    private ScalarExpr parseScalarExpr() {
        enterDepth();
        try {
            return parseScalarExprNoDepth();
        } finally {
            exitDepth();
        }
    }

    private ScalarExpr parseScalarExprNoDepth() {
        ScalarExpr left = parseMultiplicative();
        return finishAdditive(left);
    }

    private ScalarExpr finishArithmetic(ScalarExpr left) {
        return finishAdditive(finishMultiplicative(left));
    }

    private ScalarExpr finishAdditive(ScalarExpr left) {
        if (peek().kind() != Kind.PLUS && peek().kind() != Kind.MINUS) {
            return left;
        }
        List<ArithTerm> terms = new ArrayList<>();
        while (peek().kind() == Kind.PLUS || peek().kind() == Kind.MINUS) {
            ArithOp op = advance().kind() == Kind.PLUS ? ArithOp.ADD : ArithOp.SUB;
            ScalarExpr right = parseMultiplicative();
            validateArithmeticOperands(left, right);
            terms.add(new ArithTerm(op, right));
        }
        return new ArithChain(left, terms);
    }

    private ScalarExpr parseMultiplicative() {
        ScalarExpr left = parseUnary();
        return finishMultiplicative(left);
    }

    private ScalarExpr finishMultiplicative(ScalarExpr left) {
        if (peek().kind() != Kind.STAR && peek().kind() != Kind.SLASH) {
            return left;
        }
        List<ArithTerm> terms = new ArrayList<>();
        while (peek().kind() == Kind.STAR || peek().kind() == Kind.SLASH) {
            ArithOp op = advance().kind() == Kind.STAR ? ArithOp.MUL : ArithOp.DIV;
            ScalarExpr right = parseUnary();
            validateArithmeticOperands(left, right);
            terms.add(new ArithTerm(op, right));
        }
        return new ArithChain(left, terms);
    }

    private ScalarExpr parseUnary() {
        if (match(Kind.MINUS)) {
            if (peek().kind() == Kind.MINUS) {
                throw new IllegalArgumentException("Chained unary minus is not allowed.");
            }
            enterDepth();
            try {
                ScalarExpr operand = parseUnary();
                if (isNonNumericLiteral(operand)) {
                    throw new IllegalArgumentException("Non-numeric literal operand in unary minus.");
                }
                return new UnaryMinus(operand);
            } finally {
                exitDepth();
            }
        }
        return parsePrimaryScalar();
    }

    private ScalarExpr parsePrimaryScalar() {
        SqlToken token = peek();
        return switch (token.kind()) {
            case PARAM -> {
                advance();
                yield new Param(token.text());
            }
            case STRING -> {
                advance();
                if (token.text().isEmpty()) {
                    throw new IllegalArgumentException("Empty string literal is not allowed.");
                }
                yield new StringLiteral(token.text());
            }
            case NUMBER -> {
                advance();
                yield new NumberLiteral(token.text());
            }
            case DATE_LITERAL -> {
                advance();
                yield new DateLiteral(token.text());
            }
            case TIMESTAMP_LITERAL -> {
                advance();
                yield new TimestampLiteral(token.text());
            }
            case TRUE -> {
                advance();
                yield new BooleanLiteral(true);
            }
            case FALSE -> {
                advance();
                yield new BooleanLiteral(false);
            }
            case NULL -> {
                advance();
                yield new NullLiteral();
            }
            case LPAREN -> {
                advance();
                ScalarExpr inner = parseScalarExpr();
                expect(Kind.RPAREN, "Expected ')'");
                yield new ParenScalar(inner);
            }
            case CASE -> parseCaseWhen();
            case COUNT, SUM, MIN, MAX, AVG -> parseAggregate();
            case COALESCE -> parseCoalesce();
            case LOWER -> parseCaseTransform(CaseFunc.LOWER);
            case UPPER -> parseCaseTransform(CaseFunc.UPPER);
            case OCTET_LENGTH -> parseOctetLength();
            case SUBSTRING -> parseSubstring();
            case POSITION -> parsePosition();
            case EXTRACT -> parseExtract();
            case CAST -> parseCast();
            case IDENT, FIRST, LAST -> {
                if (peekAt(1).kind() == Kind.LPAREN) {
                    throw new IllegalArgumentException("Unsupported SQL function at offset " + token.offset() + ".");
                }
                if (isDisallowedIdentifier(token.text())) {
                    throw new IllegalArgumentException("Disallowed SQL identifier at offset " + token.offset() + ".");
                }
                yield new Column(parseColumnRef());
            }
            default -> throw unexpected("Expected scalar expression");
        };
    }

    private CaseWhen parseCaseWhen() {
        expect(Kind.CASE, "Expected CASE");
        enterDepth();
        try {
            List<WhenClause> whens = new ArrayList<>();
            if (peek().kind() != Kind.WHEN) {
                throw unexpected("Searched CASE requires at least one WHEN clause");
            }
            while (match(Kind.WHEN)) {
                Predicate condition = parsePredicate();
                expect(Kind.THEN, "Expected THEN after WHEN condition");
                ScalarExpr result = parseScalarExpr();
                whens.add(new WhenClause(condition, result));
            }
            ScalarExpr elseExpr = null;
            if (match(Kind.ELSE)) {
                elseExpr = parseScalarExpr();
            }
            expect(Kind.END, "Expected END to close CASE expression");
            return new CaseWhen(whens, elseExpr);
        } finally {
            exitDepth();
        }
    }

    private Aggregate parseAggregate() {
        Kind kind = advance().kind();
        AggFunc func = switch (kind) {
            case COUNT -> AggFunc.COUNT;
            case SUM -> AggFunc.SUM;
            case MIN -> AggFunc.MIN;
            case MAX -> AggFunc.MAX;
            case AVG -> AggFunc.AVG;
            default -> throw unexpected("Expected aggregate function");
        };
        expect(Kind.LPAREN, "Expected '(' after aggregate function");
        boolean distinct = match(Kind.DISTINCT);
        if (match(Kind.STAR)) {
            if (func != AggFunc.COUNT || distinct) {
                throw new IllegalArgumentException("Wildcard '*' is only allowed in COUNT(*).");
            }
            expect(Kind.RPAREN, "Expected ')' after COUNT(*)");
            return new Aggregate(func, false, true, null);
        }
        ScalarExpr arg = parseScalarExpr();
        expect(Kind.RPAREN, "Expected ')' after aggregate argument");
        return new Aggregate(func, distinct, false, arg);
    }

    private Coalesce parseCoalesce() {
        expect(Kind.COALESCE, "Expected COALESCE");
        expect(Kind.LPAREN, "Expected '(' after COALESCE");
        List<ScalarExpr> args = new ArrayList<>();
        do {
            args.add(parseScalarExpr());
        } while (match(Kind.COMMA));
        expect(Kind.RPAREN, "Expected ')' after COALESCE arguments");
        if (args.size() < 2) {
            throw new IllegalArgumentException("COALESCE requires at least two arguments.");
        }
        return new Coalesce(args);
    }

    private CaseTransform parseCaseTransform(CaseFunc func) {
        advance(); // LOWER or UPPER
        expect(Kind.LPAREN, "Expected '('");
        ScalarExpr arg = parseScalarExpr();
        expect(Kind.RPAREN, "Expected ')'");
        return new CaseTransform(func, arg);
    }

    private OctetLength parseOctetLength() {
        expect(Kind.OCTET_LENGTH, "Expected OCTET_LENGTH");
        expect(Kind.LPAREN, "Expected '('");
        ScalarExpr arg = parseScalarExpr();
        expect(Kind.RPAREN, "Expected ')'");
        return new OctetLength(arg);
    }

    private Substring parseSubstring() {
        expect(Kind.SUBSTRING, "Expected SUBSTRING");
        expect(Kind.LPAREN, "Expected '('");
        ScalarExpr expr = parseScalarExpr();
        expect(Kind.FROM, "Expected FROM in SUBSTRING");
        ScalarExpr from = parseScalarExpr();
        expect(Kind.FOR, "Expected FOR in SUBSTRING");
        ScalarExpr length = parseScalarExpr();
        expect(Kind.RPAREN, "Expected ')'");
        validatePositiveSubstringBound(from, "SUBSTRING start");
        validatePositiveSubstringBound(length, "SUBSTRING length");
        return new Substring(expr, from, length);
    }

    private static void validatePositiveSubstringBound(ScalarExpr expr, String label) {
        ScalarExpr unwrapped = unwrapParens(expr);
        if (unwrapped instanceof UnaryMinus || isNonNumericLiteral(unwrapped) || isStaticStringResult(unwrapped)) {
            throw new IllegalArgumentException(label + " must be a positive integer.");
        }
        if (unwrapped instanceof NumberLiteral(String raw)) {
            long value = parseNonNegativeLong(raw, label + " must be a positive integer.");
            if (value < 1) {
                throw new IllegalArgumentException(label + " must be a positive integer.");
            }
        }
    }

    private Position parsePosition() {
        expect(Kind.POSITION, "Expected POSITION");
        expect(Kind.LPAREN, "Expected '('");
        ScalarExpr sought = parseScalarExpr();
        expect(Kind.IN, "Expected IN in POSITION");
        ScalarExpr within = parseScalarExpr();
        expect(Kind.RPAREN, "Expected ')'");
        return new Position(sought, within);
    }

    private Extract parseExtract() {
        expect(Kind.EXTRACT, "Expected EXTRACT");
        expect(Kind.LPAREN, "Expected '('");
        SqlDialect.TimeField field = switch (advance().kind()) {
            case YEAR -> SqlDialect.TimeField.YEAR;
            case MONTH -> SqlDialect.TimeField.MONTH;
            case DAY -> SqlDialect.TimeField.DAY;
            case HOUR -> SqlDialect.TimeField.HOUR;
            case MINUTE -> SqlDialect.TimeField.MINUTE;
            default -> throw new IllegalArgumentException("Unsupported EXTRACT field.");
        };
        expect(Kind.FROM, "Expected FROM in EXTRACT");
        ScalarExpr arg = parseScalarExpr();
        expect(Kind.RPAREN, "Expected ')'");
        if ((field == SqlDialect.TimeField.HOUR || field == SqlDialect.TimeField.MINUTE) && isStaticDateResult(arg)) {
            throw new IllegalArgumentException("EXTRACT of HOUR or MINUTE from a DATE expression is not supported.");
        }
        return new Extract(field, arg);
    }

    private static boolean isStaticDateResult(ScalarExpr expr) {
        return switch (unwrapParens(expr)) {
            case DateLiteral _ -> true;
            case Cast(_, CastType targetType) -> targetType instanceof DateType;
            case Coalesce(List<ScalarExpr> args) -> args.stream().anyMatch(ClosedSqlParser::isStaticDateResult);
            case Aggregate(AggFunc func, _, _, ScalarExpr arg) ->
                    (func == AggFunc.MIN || func == AggFunc.MAX) && arg != null && isStaticDateResult(arg);
            case CaseWhen(List<WhenClause> whens, ScalarExpr elseExpr) ->
                    whens.stream().anyMatch(w -> isStaticDateResult(w.result()))
                            || (elseExpr != null && isStaticDateResult(elseExpr));
            default -> false;
        };
    }

    private Cast parseCast() {
        expect(Kind.CAST, "Expected CAST");
        expect(Kind.LPAREN, "Expected '('");
        ScalarExpr expr = parseScalarExpr();
        expect(Kind.AS, "Expected AS in CAST");
        CastType targetType = parseCastType();
        expect(Kind.RPAREN, "Expected ')'");
        if (targetType instanceof TimestampType && isStaticStringResult(expr)) {
            throw new IllegalArgumentException("CAST of string expression to TIMESTAMP is not allowed.");
        }
        if (targetType instanceof DateType && isStaticStringResult(expr)) {
            throw new IllegalArgumentException("CAST of string expression to DATE is not allowed.");
        }
        return new Cast(expr, targetType);
    }

    private CastType parseCastType() {
        return switch (peek().kind()) {
            case SMALLINT -> {
                advance();
                yield new SmallintType();
            }
            case INTEGER -> {
                advance();
                yield new IntegerType();
            }
            case BIGINT -> {
                advance();
                yield new BigintType();
            }
            case DECIMAL -> {
                advance();
                expect(Kind.LPAREN, "Expected '(' after DECIMAL");
                SqlToken precToken = expect(Kind.NUMBER, "Expected positive integer precision for DECIMAL");
                long precision = parseNonNegativeLong(precToken.text(), "DECIMAL precision must be a positive integer.");
                expect(Kind.COMMA, "Expected ',' after DECIMAL precision");
                SqlToken scaleToken = expect(Kind.NUMBER, "Expected non-negative integer scale for DECIMAL");
                long scale = parseNonNegativeLong(scaleToken.text(), "DECIMAL scale must be a non-negative integer.");
                if (precision < 1 || precision > Integer.MAX_VALUE || scale < 0 || scale > precision) {
                    throw new IllegalArgumentException("Invalid DECIMAL precision/scale.");
                }
                expect(Kind.RPAREN, "Expected ')' after DECIMAL scale");
                yield new DecimalType((int) precision, (int) scale);
            }
            case DATE -> {
                advance();
                yield new DateType();
            }
            case TIMESTAMP -> {
                advance();
                yield new TimestampType();
            }
            case VARCHAR -> {
                advance();
                expect(Kind.LPAREN, "Expected '(' after VARCHAR");
                SqlToken lenToken = expect(Kind.NUMBER, "Expected positive integer length for VARCHAR");
                long length = parseNonNegativeLong(lenToken.text(), "VARCHAR length must be a positive integer.");
                if (length < 1 || length > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException("VARCHAR length must be a positive integer.");
                }
                expect(Kind.RPAREN, "Expected ')' after VARCHAR length");
                yield new VarcharType((int) length);
            }
            default -> throw new IllegalArgumentException("Unsupported CAST target type at offset " + peek().offset() + ".");
        };
    }

    // ---- Validation helpers ----

    private static void validateArithmeticOperands(ScalarExpr left, ScalarExpr right) {
        if (isNonNumericLiteral(left) || isNonNumericLiteral(right)) {
            throw new IllegalArgumentException("Non-numeric literal operand in arithmetic expression.");
        }
    }

    private static boolean isStaticStringResult(ScalarExpr expr) {
        return switch (unwrapParens(expr)) {
            case StringLiteral _, CaseTransform _, Substring _ -> true;
            case Cast(_, CastType targetType) -> targetType instanceof VarcharType;
            case Coalesce(List<ScalarExpr> args) -> args.stream().anyMatch(ClosedSqlParser::isStaticStringResult);
            case Aggregate(AggFunc func, _, _, ScalarExpr arg) ->
                    (func == AggFunc.MIN || func == AggFunc.MAX) && arg != null && isStaticStringResult(arg);
            case CaseWhen(List<WhenClause> whens, ScalarExpr elseExpr) ->
                    whens.stream().anyMatch(w -> isStaticStringResult(w.result()))
                            || (elseExpr != null && isStaticStringResult(elseExpr));
            default -> false;
        };
    }

    private static boolean isNonNumericLiteral(ScalarExpr expr) {
        return switch (unwrapParens(expr)) {
            case StringLiteral _, BooleanLiteral _, DateLiteral _, TimestampLiteral _, NullLiteral _ -> true;
            default -> false;
        };
    }

    private static ScalarExpr unwrapParens(ScalarExpr expr) {
        ScalarExpr current = expr;
        while (current instanceof ParenScalar(ScalarExpr inner)) {
            current = inner;
        }
        return current;
    }

    private static long parseNonNegativeLong(String raw, String message) {
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < '0' || c > '9') {
                throw new IllegalArgumentException(message);
            }
        }
        try {
            long value = Long.parseLong(raw);
            if (value < 0) {
                throw new IllegalArgumentException(message);
            }
            return value;
        } catch (NumberFormatException _) {
            throw new IllegalArgumentException(message);
        }
    }

    private static boolean isDisallowedIdentifier(String text) {
        return DISALLOWED_IDENTIFIERS.contains(text.toUpperCase(Locale.ROOT));
    }

    // ---- Token cursor ----

    private void enterDepth() {
        depth++;
        if (depth > MAX_NESTING_DEPTH) {
            throw new IllegalArgumentException("Maximum SQL nesting depth exceeded.");
        }
    }

    private void exitDepth() {
        depth--;
    }

    private SqlToken peek() {
        return tokens.get(pos);
    }

    private SqlToken peekAt(int delta) {
        int index = pos + delta;
        return index < tokens.size() ? tokens.get(index) : tokens.getLast();
    }

    private SqlToken advance() {
        SqlToken current = tokens.get(pos);
        if (pos + 1 < tokens.size()) {
            pos++;
        }
        return current;
    }

    private boolean match(Kind kind) {
        if (peek().kind() == kind) {
            advance();
            return true;
        }
        return false;
    }

    private SqlToken expect(Kind kind, String message) {
        SqlToken current = peek();
        if (current.kind() != kind) {
            throw new IllegalArgumentException(message + " at offset " + current.offset() + ".");
        }
        return advance();
    }

    private @Untainted String expectIdentifier() {
        SqlToken current = peek();
        if (!isIdentifierToken(current.kind())) {
            throw new IllegalArgumentException("Expected identifier at offset " + current.offset() + ".");
        }
        if (isDisallowedIdentifier(current.text())) {
            throw new IllegalArgumentException("Disallowed SQL identifier at offset " + current.offset() + ".");
        }
        advance();
        return current.text();
    }

    private static boolean isIdentifierToken(Kind kind) {
        return switch (kind) {
            case IDENT, FIRST, LAST -> true;
            default -> false;
        };
    }

    private IllegalArgumentException unexpected(String message) {
        return new IllegalArgumentException(message + " at offset " + peek().offset() + ".");
    }
}
