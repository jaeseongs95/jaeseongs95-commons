// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.query.SqlAst.AggFunc;
import io.github.jaeseongs95.commons.database.query.SqlAst.Aggregate;
import io.github.jaeseongs95.commons.database.query.SqlAst.And;
import io.github.jaeseongs95.commons.database.query.SqlAst.ArithOp;
import io.github.jaeseongs95.commons.database.query.SqlAst.Arithmetic;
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
import io.github.jaeseongs95.commons.database.query.SqlAst.Delete;
import io.github.jaeseongs95.commons.database.query.SqlAst.DropIndex;
import io.github.jaeseongs95.commons.database.query.SqlAst.ExprItem;
import io.github.jaeseongs95.commons.database.query.SqlAst.Extract;
import io.github.jaeseongs95.commons.database.query.SqlAst.In;
import io.github.jaeseongs95.commons.database.query.SqlAst.Insert;
import io.github.jaeseongs95.commons.database.query.SqlAst.IntLiteral;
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
            DdlSyntax.SortDirection direction = DdlSyntax.SortDirection.ASC;
            if (match(Kind.ASC)) {
                direction = DdlSyntax.SortDirection.ASC;
            } else if (match(Kind.DESC)) {
                direction = DdlSyntax.SortDirection.DESC;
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
            DdlSyntax.SortDirection direction = DdlSyntax.SortDirection.ASC;
            if (match(Kind.ASC)) {
                direction = DdlSyntax.SortDirection.ASC;
            } else if (match(Kind.DESC)) {
                direction = DdlSyntax.SortDirection.DESC;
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
        boolean isUnion = branches.size() > 1;
        if (isUnion) {
            for (Select branch : branches) {
                if (branch.from() == null) {
                    throw new IllegalArgumentException("UNION ALL branches require a FROM clause.");
                }
            }
            for (OrderItem item : orderBy) {
                if (containsQualifiedColumn(item.expr())) {
                    throw new IllegalArgumentException("Qualified column references are not allowed in UNION ALL ORDER BY.");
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
            if (!single.joins().isEmpty()
                    || single.where() != null
                    || !single.groupBy().isEmpty()
                    || single.having() != null
                    || forUpdate
                    || !orderBy.isEmpty()
                    || offset != null
                    || limit != null) {
                throw new IllegalArgumentException("Scalar SELECT without FROM cannot include table clauses.");
            }
            for (SelectItem item : single.projection()) {
                if (!(item instanceof ExprItem)) {
                    throw new IllegalArgumentException("Wildcard projection requires a FROM clause.");
                }
            }
        }

        if (forUpdate) {
            if (single.distinct()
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

    private static boolean containsQualifiedColumn(ScalarExpr expr) {
        return switch (expr) {
            case Column(ColumnRef ref) -> ref.qualifier() != null;
            case Param _, StringLiteral _, NumberLiteral _, BooleanLiteral _, NullLiteral _, TimestampLiteral _ -> false;
            case UnaryMinus(ScalarExpr operand) -> containsQualifiedColumn(operand);
            case Arithmetic(_, ScalarExpr left, ScalarExpr right) ->
                    containsQualifiedColumn(left) || containsQualifiedColumn(right);
            case Aggregate(_, _, _, ScalarExpr arg) -> arg != null && containsQualifiedColumn(arg);
            case Coalesce(List<ScalarExpr> args) -> args.stream().anyMatch(ClosedSqlParser::containsQualifiedColumn);
            case CaseTransform(_, ScalarExpr arg) -> containsQualifiedColumn(arg);
            case OctetLength(ScalarExpr arg) -> containsQualifiedColumn(arg);
            case Substring(ScalarExpr e, ScalarExpr from, ScalarExpr len) ->
                    containsQualifiedColumn(e) || containsQualifiedColumn(from) || containsQualifiedColumn(len);
            case Position(ScalarExpr sought, ScalarExpr within) ->
                    containsQualifiedColumn(sought) || containsQualifiedColumn(within);
            case Extract(_, ScalarExpr arg) -> containsQualifiedColumn(arg);
            case Cast(ScalarExpr e, _) -> containsQualifiedColumn(e);
            case CaseWhen(List<WhenClause> whens, ScalarExpr elseExpr) ->
                    whens.stream().anyMatch(w -> containsQualifiedColumn(w.condition()) || containsQualifiedColumn(w.result()))
                            || (elseExpr != null && containsQualifiedColumn(elseExpr));
            case ParenScalar(ScalarExpr inner) -> containsQualifiedColumn(inner);
        };
    }

    private static boolean containsQualifiedColumn(Predicate pred) {
        return switch (pred) {
            case And(Predicate l, Predicate r) -> containsQualifiedColumn(l) || containsQualifiedColumn(r);
            case Or(Predicate l, Predicate r) -> containsQualifiedColumn(l) || containsQualifiedColumn(r);
            case Not(Predicate op) -> containsQualifiedColumn(op);
            case Comparison(ScalarExpr l, _, ScalarExpr r) ->
                    containsQualifiedColumn(l) || containsQualifiedColumn(r);
            case IsNull(ScalarExpr e, _) -> containsQualifiedColumn(e);
            case In(ScalarExpr e, List<ScalarExpr> vals, _) ->
                    containsQualifiedColumn(e) || vals.stream().anyMatch(ClosedSqlParser::containsQualifiedColumn);
            case Between(ScalarExpr e, ScalarExpr low, ScalarExpr high, _) ->
                    containsQualifiedColumn(e) || containsQualifiedColumn(low) || containsQualifiedColumn(high);
            case Like(ScalarExpr e, ScalarExpr pat, _, _) ->
                    containsQualifiedColumn(e) || containsQualifiedColumn(pat);
            case ParenPredicate(Predicate inner) -> containsQualifiedColumn(inner);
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
        TableRef table = parseTableRef(true);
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
        TableRef table = parseTableRef(true);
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
            } else if (peek().kind() == Kind.IDENT) {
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
        Object left = parseAndNode();
        while (match(Kind.OR)) {
            Predicate leftPred = requirePredicate(left);
            Predicate rightPred = requirePredicate(parseAndNode());
            left = new Or(leftPred, rightPred);
        }
        return left;
    }

    private Object parseAndNode() {
        Object left = parseNotNode();
        while (match(Kind.AND)) {
            Predicate leftPred = requirePredicate(left);
            Predicate rightPred = requirePredicate(parseNotNode());
            left = new And(leftPred, rightPred);
        }
        return left;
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
            return validatedComparison(lhs, compOp, rhs);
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
        return switch (peek().kind()) {
            case EQ -> {
                advance();
                yield CompOp.EQ;
            }
            case NEQ -> {
                advance();
                yield CompOp.NEQ;
            }
            case LT -> {
                advance();
                yield CompOp.LT;
            }
            case LTE -> {
                advance();
                yield CompOp.LTE;
            }
            case GT -> {
                advance();
                yield CompOp.GT;
            }
            case GTE -> {
                advance();
                yield CompOp.GTE;
            }
            default -> null;
        };
    }

    private static Comparison validatedComparison(ScalarExpr left, CompOp op, ScalarExpr right) {
        if ((op == CompOp.EQ || op == CompOp.NEQ) && (isEmptyStringLiteral(left) || isEmptyStringLiteral(right))) {
            throw new IllegalArgumentException("Empty string literal comparison is not allowed.");
        }
        return new Comparison(left, op, right);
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
        while (peek().kind() == Kind.PLUS || peek().kind() == Kind.MINUS) {
            ArithOp op = advance().kind() == Kind.PLUS ? ArithOp.ADD : ArithOp.SUB;
            ScalarExpr right = parseMultiplicative();
            validateArithmeticOperands(left, right);
            left = new Arithmetic(op, left, right);
        }
        return left;
    }

    private ScalarExpr parseMultiplicative() {
        ScalarExpr left = parseUnary();
        return finishMultiplicative(left);
    }

    private ScalarExpr finishMultiplicative(ScalarExpr left) {
        while (peek().kind() == Kind.STAR || peek().kind() == Kind.SLASH) {
            ArithOp op = advance().kind() == Kind.STAR ? ArithOp.MUL : ArithOp.DIV;
            ScalarExpr right = parseUnary();
            validateArithmeticOperands(left, right);
            left = new Arithmetic(op, left, right);
        }
        return left;
    }

    private ScalarExpr parseUnary() {
        if (match(Kind.MINUS)) {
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
                yield new StringLiteral(token.text());
            }
            case NUMBER -> {
                advance();
                yield new NumberLiteral(token.text());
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
            case IDENT, YEAR, MONTH, DAY, HOUR, MINUTE, FIRST, LAST, ONLY, ROWS -> {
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
        if (unwrapped instanceof UnaryMinus) {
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
        return new Extract(field, arg);
    }

    private Cast parseCast() {
        expect(Kind.CAST, "Expected CAST");
        expect(Kind.LPAREN, "Expected '('");
        ScalarExpr expr = parseScalarExpr();
        expect(Kind.AS, "Expected AS in CAST");
        CastType targetType = parseCastType();
        expect(Kind.RPAREN, "Expected ')'");
        if (targetType instanceof TimestampType && unwrapParens(expr) instanceof StringLiteral) {
            throw new IllegalArgumentException("CAST of string literal to TIMESTAMP is not allowed.");
        }
        return new Cast(expr, targetType);
    }

    private CastType parseCastType() {
        return switch (peek().kind()) {
            case BIGINT -> {
                advance();
                yield new BigintType();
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

    private static boolean isEmptyStringLiteral(ScalarExpr expr) {
        return unwrapParens(expr) instanceof StringLiteral(String value) && value.isEmpty();
    }

    private static boolean isNonNumericLiteral(ScalarExpr expr) {
        return switch (unwrapParens(expr)) {
            case StringLiteral _, BooleanLiteral _, TimestampLiteral _, NullLiteral _ -> true;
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
        return "ROWNUM".equals(text.toUpperCase(Locale.ROOT));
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
        advance();
        return current.text();
    }

    private static boolean isIdentifierToken(Kind kind) {
        return switch (kind) {
            case IDENT, YEAR, MONTH, DAY, HOUR, MINUTE, FIRST, LAST, ONLY, ROWS -> true;
            default -> false;
        };
    }

    private IllegalArgumentException unexpected(String message) {
        return new IllegalArgumentException(message + " at offset " + peek().offset() + ".");
    }
}
