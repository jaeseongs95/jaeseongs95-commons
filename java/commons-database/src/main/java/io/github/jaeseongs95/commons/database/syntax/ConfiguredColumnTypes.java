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
    private final ColumnTypeTemplates.@Nullable ParsedTemplate decimalTemplate;
    private final ColumnTypeTemplates.@Nullable ParsedTemplate charTemplate;
    private final ColumnTypeTemplates.@Nullable ParsedTemplate varcharTemplate;
    private final ColumnTypeTemplates.@Nullable ParsedTemplate nvarcharTemplate;
    private final @Nullable @Untainted String clobOverride;
    private final @Nullable @Untainted String dateOverride;
    private final @Nullable @Untainted String timestampOverride;
    private final ColumnTypeTemplates.@Nullable ParsedTemplate varbinaryTemplate;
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
        this(Objects.requireNonNull(delegate, "delegate"), ColumnTypeOverrides.validateTypeMap(overrides), true);
    }

    ConfiguredColumnTypes(ColumnTypes delegate, Map<String, @Untainted String> validatedOverrides, boolean alreadyValidated) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        Map<String, @Untainted String> resolved = alreadyValidated ? validatedOverrides : ColumnTypeOverrides.validateTypeMap(validatedOverrides);
        this.booleanOverride = renderIfPresent("boolean", readEntry(resolved, "boolean"));
        this.smallintOverride = renderIfPresent("smallint", readEntry(resolved, "smallint"));
        this.integerOverride = renderIfPresent("integer", readEntry(resolved, "integer"));
        this.bigintOverride = renderIfPresent("bigint", readEntry(resolved, "bigint"));
        this.decimalTemplate = parseIfPresent("decimal", readEntry(resolved, "decimal"));
        this.charTemplate = parseIfPresent("char", readEntry(resolved, "char"));
        this.varcharTemplate = parseIfPresent("varchar", readEntry(resolved, "varchar"));
        this.nvarcharTemplate = parseIfPresent("nvarchar", readEntry(resolved, "nvarchar"));
        this.clobOverride = renderIfPresent("clob", readEntry(resolved, "clob"));
        this.dateOverride = renderIfPresent("date", readEntry(resolved, "date"));
        this.timestampOverride = renderIfPresent("timestamp", readEntry(resolved, "timestamp"));
        this.varbinaryTemplate = parseIfPresent("varbinary", readEntry(resolved, "varbinary"));
        this.blobOverride = renderIfPresent("blob", readEntry(resolved, "blob"));
    }

    private static @Nullable String readEntry(Map<String, @Untainted String> resolved, String key) {
        return resolved.get(key);
    }

    private static @Nullable @Untainted String renderIfPresent(String key, @Nullable String template) {
        return template != null ? ColumnTypeTemplates.renderFixed(key, template) : null;
    }

    private static ColumnTypeTemplates.@Nullable ParsedTemplate parseIfPresent(String key, @Nullable String template) {
        return template != null ? ColumnTypeTemplates.parseTemplate(key, template) : null;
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
    public @Untainted String decimalType(@Untainted int precision, @Untainted int scale) {
        ColumnTypes.requireDecimalPrecisionAndScale(precision, scale);
        return decimalTemplate != null
                ? decimalTemplate.render(null, precision, scale)
                : delegate.decimalType(precision, scale);
    }

    @Override
    public @Untainted String charType(@Untainted int length) {
        ColumnTypes.requirePositiveLength(length);
        return charTemplate != null
                ? charTemplate.render(length, null, null)
                : delegate.charType(length);
    }

    @Override
    public @Untainted String varcharType(@Untainted int length) {
        ColumnTypes.requirePositiveLength(length);
        return varcharTemplate != null
                ? varcharTemplate.render(length, null, null)
                : delegate.varcharType(length);
    }

    @Override
    public @Untainted String nvarcharType(@Untainted int length) {
        ColumnTypes.requirePositiveLength(length);
        return nvarcharTemplate != null
                ? nvarcharTemplate.render(length, null, null)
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
    public @Untainted String varbinaryType(@Untainted int length) {
        ColumnTypes.requirePositiveLength(length);
        return varbinaryTemplate != null
                ? varbinaryTemplate.render(length, null, null)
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
