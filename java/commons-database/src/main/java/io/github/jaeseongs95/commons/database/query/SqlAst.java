// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import java.util.List;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/**
 * Immutable abstract syntax tree for the closed ANSI SQL grammar.
 */
final class SqlAst {
    private SqlAst() {
    }

    sealed interface Statement permits CreateIndex, DropIndex, SelectUnion, Insert, Update, Delete {
    }

    record CreateIndex(DdlSyntax.IndexDefinition definition) implements Statement {
    }

    record DropIndex(DdlSyntax.IndexRef ref) implements Statement {
    }

    record SelectUnion(
            List<Select> branches,
            List<OrderItem> orderBy,
            @Nullable ValueOrParam offset,
            @Nullable ValueOrParam limit,
            boolean forUpdate) implements Statement {
    }

    record Select(
            boolean distinct,
            List<SelectItem> projection,
            @Nullable TableRef from,
            List<Join> joins,
            @Nullable Predicate where,
            List<ColumnRef> groupBy,
            @Nullable Predicate having) {
    }

    record Insert(TableRef table, List<@Untainted String> columns, List<ScalarExpr> values) implements Statement {
    }

    record Update(TableRef table, List<Assignment> assignments, @Nullable Predicate where) implements Statement {
    }

    record Delete(TableRef table, @Nullable Predicate where) implements Statement {
    }

    sealed interface SelectItem permits StarItem, QualifiedStarItem, ExprItem {
    }

    record StarItem() implements SelectItem {
    }

    record QualifiedStarItem(@Untainted String qualifier) implements SelectItem {
    }

    record ExprItem(ScalarExpr expr, @Nullable @Untainted String alias) implements SelectItem {
    }

    record TableRef(@Nullable @Untainted String schema, @Untainted String table, @Nullable @Untainted String alias) {
    }

    record ColumnRef(@Nullable @Untainted String qualifier, @Untainted String column) {
    }

    enum JoinType {
        INNER,
        LEFT
    }

    record Join(JoinType type, TableRef table, Predicate on) {
    }

    record Assignment(@Untainted String column, ScalarExpr value) {
    }

    enum NullOrder {
        FIRST,
        LAST
    }

    record OrderItem(ScalarExpr expr, DdlSyntax.SortDirection direction, @Nullable NullOrder nullOrder) {
    }

    sealed interface ValueOrParam permits IntLiteral, ParamValue {
    }

    record IntLiteral(long value) implements ValueOrParam {
    }

    record ParamValue(String name) implements ValueOrParam {
    }

    sealed interface Predicate permits And, Or, Not, Comparison, IsNull, In, Between, Like, ParenPredicate {
    }

    record And(List<Predicate> terms) implements Predicate {
    }

    record Or(List<Predicate> terms) implements Predicate {
    }

    record Not(Predicate operand) implements Predicate {
    }

    enum CompOp {
        EQ,
        NEQ,
        LT,
        LTE,
        GT,
        GTE
    }

    record Comparison(ScalarExpr left, CompOp op, ScalarExpr right) implements Predicate {
    }

    record IsNull(ScalarExpr expr, boolean negated) implements Predicate {
    }

    record In(ScalarExpr expr, List<ScalarExpr> values, boolean negated) implements Predicate {
    }

    record Between(ScalarExpr expr, ScalarExpr low, ScalarExpr high, boolean negated) implements Predicate {
    }

    record Like(ScalarExpr expr, ScalarExpr pattern, char escapeChar, boolean negated) implements Predicate {
    }

    record ParenPredicate(Predicate inner) implements Predicate {
    }

    sealed interface ScalarExpr permits Column, Param, StringLiteral, NumberLiteral, BooleanLiteral, NullLiteral,
            DateLiteral, TimestampLiteral, UnaryMinus, ArithChain, Aggregate, Coalesce, CaseTransform, OctetLength,
            Substring, Position, Extract, Cast, CaseWhen, ParenScalar {
    }

    record Column(ColumnRef ref) implements ScalarExpr {
    }

    record Param(String name) implements ScalarExpr {
    }

    record StringLiteral(@Untainted String value) implements ScalarExpr {
    }

    record NumberLiteral(@Untainted String raw) implements ScalarExpr {
    }

    record BooleanLiteral(boolean value) implements ScalarExpr {
    }

    record NullLiteral() implements ScalarExpr {
    }

    record DateLiteral(@Untainted String iso) implements ScalarExpr {
    }

    record TimestampLiteral(@Untainted String iso) implements ScalarExpr {
    }

    record UnaryMinus(ScalarExpr operand) implements ScalarExpr {
    }

    enum ArithOp {
        ADD,
        SUB,
        MUL,
        DIV
    }

    record ArithTerm(ArithOp op, ScalarExpr operand) {
    }

    record ArithChain(ScalarExpr first, List<ArithTerm> rest) implements ScalarExpr {
    }

    enum AggFunc {
        COUNT,
        SUM,
        MIN,
        MAX,
        AVG
    }

    record Aggregate(AggFunc func, boolean distinct, boolean star, @Nullable ScalarExpr arg) implements ScalarExpr {
    }

    record Coalesce(List<ScalarExpr> args) implements ScalarExpr {
    }

    enum CaseFunc {
        LOWER,
        UPPER
    }

    record CaseTransform(CaseFunc func, ScalarExpr arg) implements ScalarExpr {
    }

    record OctetLength(ScalarExpr arg) implements ScalarExpr {
    }

    record Substring(ScalarExpr expr, ScalarExpr from, ScalarExpr length) implements ScalarExpr {
    }

    record Position(ScalarExpr sought, ScalarExpr within) implements ScalarExpr {
    }

    record Extract(SqlDialect.TimeField field, ScalarExpr arg) implements ScalarExpr {
    }

    record Cast(ScalarExpr expr, CastType targetType) implements ScalarExpr {
    }

    sealed interface CastType permits SmallintType, IntegerType, BigintType, DecimalType, VarcharType, DateType, TimestampType {
    }

    record SmallintType() implements CastType {
    }

    record IntegerType() implements CastType {
    }

    record BigintType() implements CastType {
    }

    record DecimalType(int precision, int scale) implements CastType {
    }

    record VarcharType(int length) implements CastType {
    }

    record DateType() implements CastType {
    }

    record TimestampType() implements CastType {
    }

    record WhenClause(Predicate condition, ScalarExpr result) {
    }

    record CaseWhen(List<WhenClause> whens, @Nullable ScalarExpr elseExpr) implements ScalarExpr {
    }

    record ParenScalar(ScalarExpr inner) implements ScalarExpr {
    }
}
