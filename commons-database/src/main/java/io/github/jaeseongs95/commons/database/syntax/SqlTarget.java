// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

/**
 * Bundles the three syntax axes of a target database product—its query dialect ({@link SqlDialect}),
 * column type spellings ({@link ColumnTypes}), and DDL/function syntax ({@link DdlSyntax})—so
 * closed ANSI SQL compilers and conformance tests do not depend on {@code DatabaseProduct}.
 */
public interface SqlTarget {
    /**
     * Returns the query dialect of the target database.
     *
     * @return the target {@link SqlDialect}
     */
    SqlDialect dialect();

    /**
     * Returns the column type spellings of the target database.
     *
     * @return the target {@link ColumnTypes}
     */
    ColumnTypes columnTypes();

    /**
     * Returns the DDL and scalar function syntax of the target database.
     *
     * @return the target {@link DdlSyntax}
     */
    DdlSyntax ddl();
}
