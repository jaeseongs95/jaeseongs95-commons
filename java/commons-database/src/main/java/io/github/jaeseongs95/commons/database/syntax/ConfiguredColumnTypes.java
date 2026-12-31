// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.util.Map;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * {@link ColumnTypes} decorator that applies validated {@link ColumnTypeTemplates} overrides over a
 * delegate implementation. {@link #booleanLiteral(boolean)} and {@link #identityClause()} always
 * delegate unchanged.
 */
public final class ConfiguredColumnTypes implements ColumnTypes {
    private final ColumnTypes delegate;
    private final @Nullable @Untainted String booleanOverride;
    private final @Nullable @Untainted String smallintOverride;
    private final @Nullable @Untainted String integerOverride;
    private final @Nullable @Untainted String bigintOverride;
    private final @Nullable @Untainted String decimalTemplate;
    private final @Nullable @Untainted String charTemplate;
    private final @Nullable @Untainted String varcharTemplate;
    private final @Nullable @Untainted String nvarcharTemplate;
    private final @Nullable @Untainted String clobOverride;
    private final @Nullable @Untainted String dateOverride;
    private final @Nullable @Untainted String timestampOverride;
    private final @Nullable @Untainted String varbinaryTemplate;
    private final @Nullable @Untainted String blobOverride;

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
        this(delegate, ColumnTypeOverrides.validateTypeMap(overrides), true);
    }

    ConfiguredColumnTypes(ColumnTypes delegate, Map<String, @Untainted String> validatedOverrides, boolean alreadyValidated) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        Map<String, @Untainted String> resolved = alreadyValidated ? validatedOverrides : ColumnTypeOverrides.validateTypeMap(validatedOverrides);
        this.booleanOverride = renderIfPresent("boolean", resolved.get("boolean"));
        this.smallintOverride = renderIfPresent("smallint", resolved.get("smallint"));
        this.integerOverride = renderIfPresent("integer", resolved.get("integer"));
        this.bigintOverride = renderIfPresent("bigint", resolved.get("bigint"));
        this.decimalTemplate = resolved.get("decimal");
        this.charTemplate = resolved.get("char");
        this.varcharTemplate = resolved.get("varchar");
        this.nvarcharTemplate = resolved.get("nvarchar");
        this.clobOverride = renderIfPresent("clob", resolved.get("clob"));
        this.dateOverride = renderIfPresent("date", resolved.get("date"));
        this.timestampOverride = renderIfPresent("timestamp", resolved.get("timestamp"));
        this.varbinaryTemplate = resolved.get("varbinary");
        this.blobOverride = renderIfPresent("blob", resolved.get("blob"));
    }

    private static @Nullable @Untainted String renderIfPresent(String key, @Nullable @Untainted String template) {
        return template != null ? ColumnTypeTemplates.renderFixed(key, template) : null;
    }

    @Override
    public @Untainted String booleanType() {
        return booleanOverride != null ? booleanOverride : delegate.booleanType();
    }

    @Override
    public @Untainted String booleanLiteral(boolean value) {
        return delegate.booleanLiteral(value);
    }

    @Override
    public @Untainted String smallintType() {
        return smallintOverride != null ? smallintOverride : delegate.smallintType();
    }

    @Override
    public @Untainted String integerType() {
        return integerOverride != null ? integerOverride : delegate.integerType();
    }

    @Override
    public @Untainted String bigintType() {
        return bigintOverride != null ? bigintOverride : delegate.bigintType();
    }

    @Override
    public @Untainted String decimalType(int precision, int scale) {
        ColumnTypes.requireDecimalPrecisionAndScale(precision, scale);
        return decimalTemplate != null
                ? ColumnTypeTemplates.renderDecimal(decimalTemplate, precision, scale)
                : delegate.decimalType(precision, scale);
    }

    @Override
    public @Untainted String charType(int length) {
        ColumnTypes.requirePositiveLength(length);
        return charTemplate != null
                ? ColumnTypeTemplates.renderLength("char", charTemplate, length)
                : delegate.charType(length);
    }

    @Override
    public @Untainted String varcharType(int length) {
        ColumnTypes.requirePositiveLength(length);
        return varcharTemplate != null
                ? ColumnTypeTemplates.renderLength("varchar", varcharTemplate, length)
                : delegate.varcharType(length);
    }

    @Override
    public @Untainted String nvarcharType(int length) {
        ColumnTypes.requirePositiveLength(length);
        return nvarcharTemplate != null
                ? ColumnTypeTemplates.renderLength("nvarchar", nvarcharTemplate, length)
                : delegate.nvarcharType(length);
    }

    @Override
    public @Untainted String clobType() {
        return clobOverride != null ? clobOverride : delegate.clobType();
    }

    @Override
    public @Untainted String dateType() {
        return dateOverride != null ? dateOverride : delegate.dateType();
    }

    @Override
    public @Untainted String timestampType() {
        return timestampOverride != null ? timestampOverride : delegate.timestampType();
    }

    @Override
    public @Untainted String varbinaryType(int length) {
        ColumnTypes.requirePositiveLength(length);
        return varbinaryTemplate != null
                ? ColumnTypeTemplates.renderLength("varbinary", varbinaryTemplate, length)
                : delegate.varbinaryType(length);
    }

    @Override
    public @Untainted String blobType() {
        return blobOverride != null ? blobOverride : delegate.blobType();
    }

    @Override
    public @Untainted String identityClause() {
        return delegate.identityClause();
    }
}
