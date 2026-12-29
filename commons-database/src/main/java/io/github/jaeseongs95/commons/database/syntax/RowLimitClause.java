// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import org.jspecify.annotations.NonNull;
import org.springframework.data.relational.core.dialect.LimitClause;

/**
 * The row limit of Spring Data's derived queries, in the spelling of the dialect, so a derived query and a hand-written one spell a limit alike.
 * The numbers are written by {@code Long.toString}, so they are the digits 0 to 9 whatever the default locale (Spring Data's own clauses format some of them with the locale's digits).
 */
public class RowLimitClause implements LimitClause {
    /** Marks the dialect spells in place of the numbers, which are put in afterwards: a number is not fixed SQL, so it is not handed where fixed SQL is asked for. */
    private static final String LIMIT = ":limit";
    private static final String OFFSET = ":offset";

    private final SqlDialect dialect;
    private final Position position;

    public RowLimitClause(SqlDialect dialect, LimitClause.Position position) {
        this.dialect = dialect;
        this.position = position;
    }

    @Override
    public @NonNull String getLimit(long limit) {
        return dialect.rowLimit(LIMIT).replace(LIMIT, Long.toString(limit));
    }

    @Override
    public @NonNull String getOffset(long offset) {
        return dialect.rowOffset(OFFSET).replace(OFFSET, Long.toString(offset));
    }

    @Override
    public @NonNull String getLimitOffset(long limit, long offset) {
        return dialect.rowLimitOffset(LIMIT, OFFSET).replace(LIMIT, Long.toString(limit)).replace(OFFSET, Long.toString(offset));
    }

    @Override
    public @NonNull Position getClausePosition() {
        return position;
    }
}
