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
    private final StringBuilder sql = new StringBuilder();
    private final List<String> bindOrder;

    private SqlEmitter(SqlTarget target, List<String> bindOrder) {
        this.target = target;
        this.bindOrder = bindOrder;
    }

    static CompiledQuery emit(SqlTarget target, Statement statement) {
        SqlEmitter emitter = new SqlEmitter(target, new ArrayList<>());
        emitter.emitStatement(statement);
        return new CompiledQuery(emitter.sql.toString(), emitter.bindOrder);
    }

    @Override
    public SqlFragmentSink text(@Untainted String fragment) {
        sql.append(fragment);
        return this;
    }

    private void emitStatement(Statement statement) {
        switch (statement) {
            case CreateIndex(DdlSyntax.IndexDefinition def) -> sql.append(target.ddl().createIndex(def));
            case DropIndex(DdlSyntax.IndexRef ref) -> sql.append(target.ddl().dropIndex(ref));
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
                sql.append(" UNION ALL ");
            }
            emitSelect(branches.get(i), union.forUpdate());
        }
        List<OrderItem> orderBy = union.orderBy();
        if (!orderBy.isEmpty()) {
            sql.append(" ORDER BY ");
            for (int i = 0; i < orderBy.size(); i++) {
                if (i > 0) {
                    sql.append(", ");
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
            target.dialect().trailingRowLockClause().ifPresent(clause -> sql.append(' ').append(clause));
        }
    }

    private void emitSelect(Select select, boolean forUpdate) {
        sql.append("SELECT ");
        if (select.distinct()) {
            sql.append("DISTINCT ");
        }
        List<SelectItem> projection = select.projection();
        for (int i = 0; i < projection.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            emitSelectItem(projection.get(i));
        }
        TableRef from = select.from();
        if (from != null) {
            sql.append(" FROM ");
            emitTableRef(from);
            if (forUpdate) {
                target.dialect().fromTableLockHint().ifPresent(hint -> sql.append(' ').append(hint));
            }
            for (Join join : select.joins()) {
                sql.append(join.type() == JoinType.LEFT ? " LEFT JOIN " : " INNER JOIN ");
                emitTableRef(join.table());
                sql.append(" ON ");
                emitPredicate(join.on());
            }
        } else {
            target.dialect().dummyFromTable().ifPresent(dummy -> sql.append(" FROM ").append(dummy));
        }
        if (select.where() != null) {
            sql.append(" WHERE ");
            emitPredicate(select.where());
        }
        List<ColumnRef> groupBy = select.groupBy();
        if (!groupBy.isEmpty()) {
            sql.append(" GROUP BY ");
            for (int i = 0; i < groupBy.size(); i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                emitColumnRef(groupBy.get(i));
            }
        }
        if (select.having() != null) {
            sql.append(" HAVING ");
            emitPredicate(select.having());
        }
    }

    private void emitSelectItem(SelectItem item) {
        switch (item) {
            case StarItem _ -> sql.append('*');
            case QualifiedStarItem(String qualifier) -> sql.append(qualifier).append(".*");
            case ExprItem(ScalarExpr expr, String alias) -> {
                emitScalar(expr);
                if (alias != null) {
                    sql.append(" AS ").append(alias);
                }
            }
        }
    }

    private void emitOrderItem(OrderItem item) {
        String dir = item.direction() == DdlSyntax.SortDirection.DESC ? " DESC" : " ASC";
        NullOrder nullOrder = item.nullOrder();
        if (nullOrder == null) {
            emitScalar(item.expr());
            sql.append(dir);
            return;
        }
        if (target.dialect().supportsOrderByNullsOrdering()) {
            emitScalar(item.expr());
            sql.append(dir);
            sql.append(nullOrder == NullOrder.FIRST ? " NULLS FIRST" : " NULLS LAST");
            return;
        }
        sql.append("CASE WHEN ");
        emitScalar(item.expr());
        sql.append(nullOrder == NullOrder.FIRST ? " IS NULL THEN 0 ELSE 1 END, " : " IS NULL THEN 1 ELSE 0 END, ");
        emitScalar(item.expr());
        sql.append(dir);
    }

    private void emitValueOrParam(ValueOrParam value) {
        switch (value) {
            case IntLiteral(long literal) -> sql.append(literal);
            case ParamValue(String name) -> {
                sql.append('?');
                bindOrder.add(name);
            }
        }
    }

    private void emitInsert(Insert insert) {
        sql.append("INSERT INTO ");
        emitTableRef(insert.table());
        sql.append(" (");
        List<@Untainted String> columns = insert.columns();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            sql.append(columns.get(i));
        }
        sql.append(") VALUES (");
        List<ScalarExpr> values = insert.values();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            emitScalar(values.get(i));
        }
        sql.append(')');
    }

    private void emitUpdate(Update update) {
        sql.append("UPDATE ");
        emitTableRef(update.table());
        sql.append(" SET ");
        List<Assignment> assignments = update.assignments();
        for (int i = 0; i < assignments.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            Assignment assignment = assignments.get(i);
            sql.append(assignment.column()).append(" = ");
            emitScalar(assignment.value());
        }
        if (update.where() != null) {
            sql.append(" WHERE ");
            emitPredicate(update.where());
        }
    }

    private void emitDelete(Delete delete) {
        sql.append("DELETE FROM ");
        emitTableRef(delete.table());
        if (delete.where() != null) {
            sql.append(" WHERE ");
            emitPredicate(delete.where());
        }
    }

    private void emitTableRef(TableRef table) {
        if (table.schema() != null) {
            sql.append(table.schema()).append('.');
        }
        sql.append(table.table());
        if (table.alias() != null) {
            sql.append(' ').append(table.alias());
        }
    }

    private void emitColumnRef(ColumnRef ref) {
        if (ref.qualifier() != null) {
            sql.append(ref.qualifier()).append('.');
        }
        sql.append(ref.column());
    }

    private void emitPredicate(Predicate predicate) {
        switch (predicate) {
            case And(List<Predicate> terms) -> {
                for (int i = 0; i < terms.size(); i++) {
                    if (i > 0) {
                        sql.append(" AND ");
                    }
                    emitPredicate(terms.get(i));
                }
            }
            case Or(List<Predicate> terms) -> {
                for (int i = 0; i < terms.size(); i++) {
                    if (i > 0) {
                        sql.append(" OR ");
                    }
                    emitPredicate(terms.get(i));
                }
            }
            case Not(Predicate operand) -> {
                sql.append("NOT ");
                emitPredicate(operand);
            }
            case Comparison(ScalarExpr left, CompOp op, ScalarExpr right) -> {
                emitScalar(left);
                sql.append(switch (op) {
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
                sql.append(negated ? " IS NOT NULL" : " IS NULL");
            }
            case In(ScalarExpr expr, List<ScalarExpr> values, boolean negated) -> {
                emitScalar(expr);
                sql.append(negated ? " NOT IN (" : " IN (");
                for (int i = 0; i < values.size(); i++) {
                    if (i > 0) {
                        sql.append(", ");
                    }
                    emitScalar(values.get(i));
                }
                sql.append(')');
            }
            case Between(ScalarExpr expr, ScalarExpr low, ScalarExpr high, boolean negated) -> {
                emitScalar(expr);
                sql.append(negated ? " NOT BETWEEN " : " BETWEEN ");
                emitScalar(low);
                sql.append(" AND ");
                emitScalar(high);
            }
            case Like(ScalarExpr expr, ScalarExpr pattern, char escapeChar, boolean negated) -> {
                emitScalar(expr);
                sql.append(negated ? " NOT LIKE " : " LIKE ");
                emitScalar(pattern);
                sql.append(" ESCAPE '");
                appendEscapedChar(escapeChar);
                sql.append('\'');
            }
            case ParenPredicate(Predicate inner) -> {
                sql.append('(');
                emitPredicate(inner);
                sql.append(')');
            }
        }
    }

    private void emitScalar(ScalarExpr expr) {
        switch (expr) {
            case Column(ColumnRef ref) -> emitColumnRef(ref);
            case Param(String name) -> {
                sql.append('?');
                bindOrder.add(name);
            }
            case StringLiteral(String value) -> {
                sql.append('\'');
                appendEscapedString(value);
                sql.append('\'');
            }
            case NumberLiteral(String raw) -> sql.append(raw);
            case BooleanLiteral(boolean value) -> sql.append(target.columnTypes().booleanLiteral(value));
            case NullLiteral _ -> sql.append("NULL");
            case DateLiteral literal -> sql.append(target.dialect().dateLiteral(literal.iso()));
            case TimestampLiteral literal -> sql.append(target.dialect().timestampLiteral(literal.iso()));
            case UnaryMinus(ScalarExpr operand) -> {
                if (operand instanceof NumberLiteral(String raw)) {
                    sql.append('-').append(raw);
                } else if (operand instanceof ParenScalar) {
                    sql.append('-');
                    emitScalar(operand);
                } else {
                    sql.append("-(");
                    emitScalar(operand);
                    sql.append(')');
                }
            }
            case ArithChain(ScalarExpr first, List<ArithTerm> rest) -> {
                emitScalar(first);
                for (ArithTerm term : rest) {
                    sql.append(switch (term.op()) {
                        case ADD -> " + ";
                        case SUB -> " - ";
                        case MUL -> " * ";
                        case DIV -> " / ";
                    });
                    if (term.op() == ArithOp.SUB && term.operand() instanceof UnaryMinus) {
                        sql.append('(');
                        emitScalar(term.operand());
                        sql.append(')');
                    } else {
                        emitScalar(term.operand());
                    }
                }
            }
            case Aggregate(AggFunc func, boolean distinct, boolean star, ScalarExpr arg) -> {
                sql.append(switch (func) {
                    case COUNT -> "COUNT(";
                    case SUM -> "SUM(";
                    case MIN -> "MIN(";
                    case MAX -> "MAX(";
                    case AVG -> "AVG(";
                });
                if (star) {
                    sql.append('*');
                } else {
                    if (distinct) {
                        sql.append("DISTINCT ");
                    }
                    if (arg != null) {
                        emitScalar(arg);
                    }
                }
                sql.append(')');
            }
            case Coalesce(List<ScalarExpr> args) -> {
                sql.append("COALESCE(");
                for (int i = 0; i < args.size(); i++) {
                    if (i > 0) {
                        sql.append(", ");
                    }
                    emitScalar(args.get(i));
                }
                sql.append(')');
            }
            case CaseTransform(CaseFunc func, ScalarExpr arg) -> {
                sql.append(func == CaseFunc.LOWER ? "LOWER(" : "UPPER(");
                emitScalar(arg);
                sql.append(')');
            }
            case OctetLength(ScalarExpr arg) -> target.ddl().emitOctetLength(this, () -> emitScalar(arg));
            case Substring(ScalarExpr e, ScalarExpr from, ScalarExpr len) ->
                    target.ddl().emitSubstring(this, () -> emitScalar(e), () -> emitScalar(from), () -> emitScalar(len));
            case Position(ScalarExpr sought, ScalarExpr within) ->
                    target.ddl().emitPosition(this, () -> emitScalar(sought), () -> emitScalar(within));
            case Extract extract -> {
                @Untainted String rendered = emitScalarToString(extract.arg());
                sql.append(target.dialect().timeField(extract.field(), rendered));
            }
            case Cast(ScalarExpr e, CastType targetType) -> {
                if (targetType instanceof DateType) {
                    target.dialect().emitCastToDate(this, () -> emitScalar(e));
                } else {
                    sql.append("CAST(");
                    emitScalar(e);
                    sql.append(" AS ");
                    sql.append(switch (targetType) {
                        case SmallintType _ -> target.dialect().castSmallintType();
                        case IntegerType _ -> target.dialect().castIntegerType();
                        case BigintType _ -> target.dialect().castBigintType();
                        case DecimalType(int precision, int scale) -> target.dialect().castDecimalType(precision, scale);
                        case VarcharType(int length) -> target.dialect().castVarcharType(length);
                        case TimestampType _ -> target.dialect().castTimestampType();
                        case DateType _ -> throw new AssertionError("unreachable");
                    });
                    sql.append(')');
                }
            }
            case CaseWhen(List<WhenClause> whens, ScalarExpr elseExpr) -> {
                sql.append("CASE");
                for (WhenClause when : whens) {
                    sql.append(" WHEN ");
                    emitPredicate(when.condition());
                    sql.append(" THEN ");
                    emitScalar(when.result());
                }
                if (elseExpr != null) {
                    sql.append(" ELSE ");
                    emitScalar(elseExpr);
                }
                sql.append(" END");
            }
            case ParenScalar(ScalarExpr inner) -> {
                sql.append('(');
                emitScalar(inner);
                sql.append(')');
            }
        }
    }

    private @Untainted String emitScalarToString(ScalarExpr expr) {
        SqlEmitter sub = new SqlEmitter(target, bindOrder);
        sub.emitScalar(expr);
        return sub.sql.toString();
    }

    private void appendEscapedString(String value) {
        for (int i = 0; i < value.length(); i++) {
            appendEscapedChar(value.charAt(i));
        }
    }

    private void appendEscapedChar(char ch) {
        if (ch == '\'') {
            sql.append("''");
        } else {
            sql.append(ch);
        }
    }
}
