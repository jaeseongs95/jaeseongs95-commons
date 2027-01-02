// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import java.util.ArrayList;
import java.util.List;

import org.checkerframework.checker.tainting.qual.Untainted;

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
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * Reconstructs target-specific SQL strictly from the validated {@link SqlAst} using only
 * {@link SqlTarget}. Never passes raw input text through verbatim and records every emitted
 * {@code ?} placeholder's parameter name in exact emission order.
 */
final class SqlEmitter implements SqlFragmentSink {
    private final SqlTarget target;
    private final List<@Untainted String> fragments = new ArrayList<>();
    private final List<String> bindOrder;

    private SqlEmitter(SqlTarget target, List<String> bindOrder) {
        this.target = target;
        this.bindOrder = bindOrder;
    }

    static CompiledQuery emit(SqlTarget target, Statement statement) {
        SqlEmitter emitter = new SqlEmitter(target, new ArrayList<>());
        emitter.emitStatement(statement);
        return new CompiledQuery(emitter.emitted(), emitter.bindOrder);
    }

    @Override
    public SqlFragmentSink text(@Untainted String fragment) {
        fragments.add(fragment);
        return this;
    }

    private @Untainted String emitted() {
        StringBuilder sql = new StringBuilder();
        for (@Untainted String fragment : fragments) {
            sql.append(fragment);
        }
        return sql.toString();
    }

    private void emitStatement(Statement statement) {
        switch (statement) {
            case CreateIndex(DdlSyntax.IndexDefinition def) -> text(target.ddl().createIndex(def));
            case DropIndex(DdlSyntax.IndexRef ref) -> text(target.ddl().dropIndex(ref));
            case SelectUnion union -> emitSelectUnion(union);
            case Insert insert -> emitInsert(insert);
            case Update update -> emitUpdate(update);
            case Delete delete -> emitDelete(delete);
        }
    }

    private void emitSelectUnion(SelectUnion union) {
        List<Select> branches = union.branches();
        for (int i = 0; i < branches.size(); i++) {
            if (i > 0) {
                text(" UNION ALL ");
            }
            emitSelect(branches.get(i), union.forUpdate());
        }
        List<OrderItem> orderBy = union.orderBy();
        if (!orderBy.isEmpty()) {
            text(" ORDER BY ");
            for (int i = 0; i < orderBy.size(); i++) {
                if (i > 0) {
                    text(", ");
                }
                emitOrderItem(orderBy.get(i));
            }
        }
        ValueOrParam offset = union.offset();
        ValueOrParam limit = union.limit();
        if (offset != null || limit != null) {
            Runnable emitOffset = offset != null ? () -> emitValueOrParam(offset) : null;
            Runnable emitLimit = limit != null ? () -> emitValueOrParam(limit) : null;
            target.dialect().emitPagination(this, emitOffset, emitLimit);
        }
        if (union.forUpdate()) {
            target.dialect().trailingRowLockClause().ifPresent(clause -> text(" ").text(clause));
        }
    }

    private void emitSelect(Select select, boolean forUpdate) {
        text("SELECT ");
        if (select.distinct()) {
            text("DISTINCT ");
        }
        List<SelectItem> projection = select.projection();
        for (int i = 0; i < projection.size(); i++) {
            if (i > 0) {
                text(", ");
            }
            emitSelectItem(projection.get(i));
        }
        TableRef from = select.from();
        if (from != null) {
            text(" FROM ");
            emitTableRef(from);
            if (forUpdate) {
                target.dialect().fromTableLockHint().ifPresent(hint -> text(" ").text(hint));
            }
            for (Join join : select.joins()) {
                text(join.type() == JoinType.LEFT ? " LEFT JOIN " : " INNER JOIN ");
                emitTableRef(join.table());
                text(" ON ");
                emitPredicate(join.on());
            }
        } else {
            target.dialect().dummyFromTable().ifPresent(dummy -> text(" FROM ").text(dummy));
        }
        if (select.where() != null) {
            text(" WHERE ");
            emitPredicate(select.where());
        }
        List<ColumnRef> groupBy = select.groupBy();
        if (!groupBy.isEmpty()) {
            text(" GROUP BY ");
            for (int i = 0; i < groupBy.size(); i++) {
                if (i > 0) {
                    text(", ");
                }
                emitColumnRef(groupBy.get(i));
            }
        }
        if (select.having() != null) {
            text(" HAVING ");
            emitPredicate(select.having());
        }
    }

    private void emitSelectItem(SelectItem item) {
        switch (item) {
            case StarItem _ -> text("*");
            case QualifiedStarItem(@Untainted String qualifier) -> text(qualifier).text(".*");
            case ExprItem(ScalarExpr expr, @Untainted String alias) -> {
                emitScalar(expr);
                if (alias != null) {
                    text(" AS ").text(alias);
                }
            }
        }
    }

    private void emitOrderItem(OrderItem item) {
        String dir = item.direction() == DdlSyntax.SortDirection.DESC ? " DESC" : " ASC";
        NullOrder nullOrder = item.nullOrder();
        if (nullOrder == null) {
            emitScalar(item.expr());
            text(dir);
            return;
        }
        if (target.dialect().supportsOrderByNullsOrdering()) {
            emitScalar(item.expr());
            text(dir);
            text(nullOrder == NullOrder.FIRST ? " NULLS FIRST" : " NULLS LAST");
            return;
        }
        text("CASE WHEN ");
        emitScalar(item.expr());
        text(nullOrder == NullOrder.FIRST ? " IS NULL THEN 0 ELSE 1 END, " : " IS NULL THEN 1 ELSE 0 END, ");
        emitScalar(item.expr());
        text(dir);
    }

    private void emitValueOrParam(ValueOrParam value) {
        switch (value) {
            case IntLiteral(@Untainted long literal) -> text(Long.toString(literal));
            case ParamValue(String name) -> {
                text("?");
                bindOrder.add(name);
            }
        }
    }

    private void emitInsert(Insert insert) {
        text("INSERT INTO ");
        emitTableRef(insert.table());
        text(" (");
        List<@Untainted String> columns = insert.columns();
        String separator = "";
        for (@Untainted String column : columns) {
            text(separator).text(column);
            separator = ", ";
        }
        text(") VALUES (");
        List<ScalarExpr> values = insert.values();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                text(", ");
            }
            emitScalar(values.get(i));
        }
        text(")");
    }

    private void emitUpdate(Update update) {
        text("UPDATE ");
        emitTableRef(update.table());
        text(" SET ");
        List<Assignment> assignments = update.assignments();
        for (int i = 0; i < assignments.size(); i++) {
            if (i > 0) {
                text(", ");
            }
            Assignment assignment = assignments.get(i);
            text(assignment.column()).text(" = ");
            emitScalar(assignment.value());
        }
        if (update.where() != null) {
            text(" WHERE ");
            emitPredicate(update.where());
        }
    }

    private void emitDelete(Delete delete) {
        text("DELETE FROM ");
        emitTableRef(delete.table());
        if (delete.where() != null) {
            text(" WHERE ");
            emitPredicate(delete.where());
        }
    }

    private void emitTableRef(TableRef table) {
        if (table.schema() != null) {
            text(table.schema()).text(".");
        }
        text(table.table());
        if (table.alias() != null) {
            text(" ").text(table.alias());
        }
    }

    private void emitColumnRef(ColumnRef ref) {
        if (ref.qualifier() != null) {
            text(ref.qualifier()).text(".");
        }
        text(ref.column());
    }

    private void emitPredicate(Predicate predicate) {
        switch (predicate) {
            case And(List<Predicate> terms) -> {
                for (int i = 0; i < terms.size(); i++) {
                    if (i > 0) {
                        text(" AND ");
                    }
                    emitPredicate(terms.get(i));
                }
            }
            case Or(List<Predicate> terms) -> {
                for (int i = 0; i < terms.size(); i++) {
                    if (i > 0) {
                        text(" OR ");
                    }
                    emitPredicate(terms.get(i));
                }
            }
            case Not(Predicate operand) -> {
                text("NOT ");
                emitPredicate(operand);
            }
            case Comparison(ScalarExpr left, CompOp op, ScalarExpr right) -> {
                emitScalar(left);
                text(switch (op) {
                    case EQ -> " = ";
                    case NEQ -> " <> ";
                    case LT -> " < ";
                    case LTE -> " <= ";
                    case GT -> " > ";
                    case GTE -> " >= ";
                });
                emitScalar(right);
            }
            case IsNull(ScalarExpr expr, boolean negated) -> {
                emitScalar(expr);
                text(negated ? " IS NOT NULL" : " IS NULL");
            }
            case In(ScalarExpr expr, List<ScalarExpr> values, boolean negated) -> {
                emitScalar(expr);
                text(negated ? " NOT IN (" : " IN (");
                for (int i = 0; i < values.size(); i++) {
                    if (i > 0) {
                        text(", ");
                    }
                    emitScalar(values.get(i));
                }
                text(")");
            }
            case Between(ScalarExpr expr, ScalarExpr low, ScalarExpr high, boolean negated) -> {
                emitScalar(expr);
                text(negated ? " NOT BETWEEN " : " BETWEEN ");
                emitScalar(low);
                text(" AND ");
                emitScalar(high);
            }
            case Like(ScalarExpr expr, ScalarExpr pattern, @Untainted char escapeChar, boolean negated) -> {
                emitScalar(expr);
                text(negated ? " NOT LIKE " : " LIKE ");
                emitScalar(pattern);
                text(" ESCAPE '");
                text(escaped(String.valueOf(escapeChar)));
                text("'");
            }
            case ParenPredicate(Predicate inner) -> {
                text("(");
                emitPredicate(inner);
                text(")");
            }
        }
    }

    private void emitScalar(ScalarExpr expr) {
        switch (expr) {
            case Column(ColumnRef ref) -> emitColumnRef(ref);
            case Param(String name) -> {
                text("?");
                bindOrder.add(name);
            }
            case StringLiteral(@Untainted String value) -> {
                text("'");
                text(escaped(value));
                text("'");
            }
            case NumberLiteral(@Untainted String raw) -> text(raw);
            case BooleanLiteral(boolean value) -> text(target.columnTypes().booleanLiteral(value));
            case NullLiteral _ -> text("NULL");
            case DateLiteral literal -> text(target.dialect().dateLiteral(literal.iso()));
            case TimestampLiteral literal -> text(target.dialect().timestampLiteral(literal.iso()));
            case UnaryMinus(ScalarExpr operand) -> {
                if (operand instanceof NumberLiteral(@Untainted String raw)) {
                    text("-").text(raw);
                } else if (operand instanceof ParenScalar) {
                    text("-");
                    emitScalar(operand);
                } else {
                    text("-(");
                    emitScalar(operand);
                    text(")");
                }
            }
            case ArithChain(ScalarExpr first, List<ArithTerm> rest) -> {
                emitScalar(first);
                for (ArithTerm term : rest) {
                    text(switch (term.op()) {
                        case ADD -> " + ";
                        case SUB -> " - ";
                        case MUL -> " * ";
                        case DIV -> " / ";
                    });
                    if (term.op() == ArithOp.SUB && term.operand() instanceof UnaryMinus) {
                        text("(");
                        emitScalar(term.operand());
                        text(")");
                    } else {
                        emitScalar(term.operand());
                    }
                }
            }
            case Aggregate(AggFunc func, boolean distinct, boolean star, ScalarExpr arg) -> {
                text(switch (func) {
                    case COUNT -> "COUNT(";
                    case SUM -> "SUM(";
                    case MIN -> "MIN(";
                    case MAX -> "MAX(";
                    case AVG -> "AVG(";
                });
                if (star) {
                    text("*");
                } else {
                    if (distinct) {
                        text("DISTINCT ");
                    }
                    if (arg != null) {
                        emitScalar(arg);
                    }
                }
                text(")");
            }
            case Coalesce(List<ScalarExpr> args) -> {
                text("COALESCE(");
                for (int i = 0; i < args.size(); i++) {
                    if (i > 0) {
                        text(", ");
                    }
                    emitScalar(args.get(i));
                }
                text(")");
            }
            case CaseTransform(CaseFunc func, ScalarExpr arg) -> {
                text(func == CaseFunc.LOWER ? "LOWER(" : "UPPER(");
                emitScalar(arg);
                text(")");
            }
            case OctetLength(ScalarExpr arg) -> target.ddl().emitOctetLength(this, () -> emitScalar(arg));
            case Substring(ScalarExpr e, ScalarExpr from, ScalarExpr len) ->
                    target.ddl().emitSubstring(this, () -> emitScalar(e), () -> emitScalar(from), () -> emitScalar(len));
            case Position(ScalarExpr sought, ScalarExpr within) ->
                    target.ddl().emitPosition(this, () -> emitScalar(sought), () -> emitScalar(within));
            case Extract extract -> {
                @Untainted String rendered = emitScalarToString(extract.arg());
                text(target.dialect().timeField(extract.field(), rendered));
            }
            case Cast(ScalarExpr e, CastType targetType) -> {
                if (targetType instanceof DateType) {
                    target.dialect().emitCastToDate(this, () -> emitScalar(e));
                } else {
                    text("CAST(");
                    emitScalar(e);
                    text(" AS ");
                    text(switch (targetType) {
                        case SmallintType _ -> target.dialect().castSmallintType();
                        case IntegerType _ -> target.dialect().castIntegerType();
                        case BigintType _ -> target.dialect().castBigintType();
                        case DecimalType(int precision, int scale) -> target.dialect().castDecimalType(precision, scale);
                        case VarcharType(int length) -> target.dialect().castVarcharType(length);
                        case TimestampType _ -> target.dialect().castTimestampType();
                        case DateType _ -> throw new AssertionError("unreachable");
                    });
                    text(")");
                }
            }
            case CaseWhen(List<WhenClause> whens, ScalarExpr elseExpr) -> {
                text("CASE");
                for (WhenClause when : whens) {
                    text(" WHEN ");
                    emitPredicate(when.condition());
                    text(" THEN ");
                    emitScalar(when.result());
                }
                if (elseExpr != null) {
                    text(" ELSE ");
                    emitScalar(elseExpr);
                }
                text(" END");
            }
            case ParenScalar(ScalarExpr inner) -> {
                text("(");
                emitScalar(inner);
                text(")");
            }
        }
    }

    private @Untainted String emitScalarToString(ScalarExpr expr) {
        SqlEmitter sub = new SqlEmitter(target, bindOrder);
        sub.emitScalar(expr);
        return sub.emitted();
    }

    private static @Untainted String escaped(@Untainted String value) {
        return value.replace("'", "''");
    }
}
