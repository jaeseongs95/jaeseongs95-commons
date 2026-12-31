// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.util.Objects;
import java.util.Optional;

/**
 * {@link SqlTarget} wrapper that keeps the delegate's {@link SqlDialect}, {@link DdlSyntax}, and
 * {@link #overrideKey()} while substituting a configured {@link ColumnTypes} implementation.
 */
public final class ConfiguredSqlTarget implements SqlTarget {
    private final SqlTarget delegate;
    private final ColumnTypes columnTypes;

    /**
     * Creates a configured target wrapping {@code delegate} with {@code columnTypes}.
     *
     * @param delegate the underlying {@link SqlTarget}
     * @param columnTypes the replacement {@link ColumnTypes}
     * @throws NullPointerException if either argument is {@code null}
     */
    public ConfiguredSqlTarget(SqlTarget delegate, ColumnTypes columnTypes) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.columnTypes = Objects.requireNonNull(columnTypes, "columnTypes");
    }

    @Override
    public SqlDialect dialect() {
        return delegate.dialect();
    }

    @Override
    public ColumnTypes columnTypes() {
        return columnTypes;
    }

    @Override
    public DdlSyntax ddl() {
        return delegate.ddl();
    }

    @Override
    public Optional<String> overrideKey() {
        return delegate.overrideKey();
    }
}
