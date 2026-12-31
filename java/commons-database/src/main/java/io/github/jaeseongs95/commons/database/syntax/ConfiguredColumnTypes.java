// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.util.Map;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;

/**
 * {@link ColumnTypes} decorator that applies validated {@link ColumnTypeTemplates} overrides over a
 * delegate implementation. {@link #booleanLiteral(boolean)} and {@link #identityClause()} always
 * delegate unchanged.
 */
public final class ConfiguredColumnTypes implements ColumnTypes {
    private final ColumnTypes delegate;
    private final Map<String, @Untainted String> overrides;

    /**
     * Creates a configured {@link ColumnTypes} wrapping {@code delegate} with validated overrides.
     *
     * @param delegate the fallback {@link ColumnTypes}
     * @param overrides map of column type override keys to template strings
     * @throws NullPointerException if {@code delegate} is {@code null}
     * @throws IllegalArgumentException if {@code overrides} is {@code null} or contains invalid
     *     or duplicated keys or invalid templates
     */
    public ConfiguredColumnTypes(ColumnTypes delegate, Map<String, String> overrides) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.overrides = ColumnTypeOverrides.validateTypeMap(overrides);
    }

    @Override
    public @Untainted String booleanType() {
        @Untainted String template = overrides.get("boolean");
        return template != null ? ColumnTypeTemplates.renderFixed("boolean", template) : delegate.booleanType();
    }

    @Override
    public @Untainted String booleanLiteral(boolean value) {
        return delegate.booleanLiteral(value);
    }

    @Override
    public @Untainted String smallintType() {
        @Untainted String template = overrides.get("smallint");
        return template != null ? ColumnTypeTemplates.renderFixed("smallint", template) : delegate.smallintType();
    }

    @Override
    public @Untainted String integerType() {
        @Untainted String template = overrides.get("integer");
        return template != null ? ColumnTypeTemplates.renderFixed("integer", template) : delegate.integerType();
    }

    @Override
    public @Untainted String bigintType() {
        @Untainted String template = overrides.get("bigint");
        return template != null ? ColumnTypeTemplates.renderFixed("bigint", template) : delegate.bigintType();
    }

    @Override
    public @Untainted String decimalType(int precision, int scale) {
        ColumnTypes.requireDecimalPrecisionAndScale(precision, scale);
        @Untainted String template = overrides.get("decimal");
        return template != null
                ? ColumnTypeTemplates.renderDecimal(template, precision, scale)
                : delegate.decimalType(precision, scale);
    }

    @Override
    public @Untainted String charType(int length) {
        ColumnTypes.requirePositiveLength(length);
        @Untainted String template = overrides.get("char");
        return template != null
                ? ColumnTypeTemplates.renderLength("char", template, length)
                : delegate.charType(length);
    }

    @Override
    public @Untainted String varcharType(int length) {
        ColumnTypes.requirePositiveLength(length);
        @Untainted String template = overrides.get("varchar");
        return template != null
                ? ColumnTypeTemplates.renderLength("varchar", template, length)
                : delegate.varcharType(length);
    }

    @Override
    public @Untainted String nvarcharType(int length) {
        ColumnTypes.requirePositiveLength(length);
        @Untainted String template = overrides.get("nvarchar");
        return template != null
                ? ColumnTypeTemplates.renderLength("nvarchar", template, length)
                : delegate.nvarcharType(length);
    }

    @Override
    public @Untainted String clobType() {
        @Untainted String template = overrides.get("clob");
        return template != null ? ColumnTypeTemplates.renderFixed("clob", template) : delegate.clobType();
    }

    @Override
    public @Untainted String dateType() {
        @Untainted String template = overrides.get("date");
        return template != null ? ColumnTypeTemplates.renderFixed("date", template) : delegate.dateType();
    }

    @Override
    public @Untainted String timestampType() {
        @Untainted String template = overrides.get("timestamp");
        return template != null ? ColumnTypeTemplates.renderFixed("timestamp", template) : delegate.timestampType();
    }

    @Override
    public @Untainted String varbinaryType(int length) {
        ColumnTypes.requirePositiveLength(length);
        @Untainted String template = overrides.get("varbinary");
        return template != null
                ? ColumnTypeTemplates.renderLength("varbinary", template, length)
                : delegate.varbinaryType(length);
    }

    @Override
    public @Untainted String blobType() {
        @Untainted String template = overrides.get("blob");
        return template != null ? ColumnTypeTemplates.renderFixed("blob", template) : delegate.blobType();
    }

    @Override
    public @Untainted String identityClause() {
        return delegate.identityClause();
    }
}
