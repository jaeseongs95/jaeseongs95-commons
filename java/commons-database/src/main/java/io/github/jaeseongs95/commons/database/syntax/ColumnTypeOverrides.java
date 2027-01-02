// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * Validated, immutable overrides for {@link ColumnTypes} with two precedence layers:
 * product-specific entries override shared {@code defaults}, which in turn override the base
 * {@link ColumnTypes} implementation. All type keys, product keys, and template strings are
 * validated fail-fast at construction via {@link ColumnTypeTemplates}.
 */
public final class ColumnTypeOverrides {
    /** Empty override configuration that leaves every base {@link ColumnTypes} unchanged. */
    public static final ColumnTypeOverrides EMPTY = new ColumnTypeOverrides(Map.of(), Map.of());

    private final Map<String, @Untainted String> defaults;
    private final Map<String, Map<String, @Untainted String>> products;

    /**
     * Creates a validated column type override configuration.
     *
     * @param defaults shared type overrides applied to every target unless overridden per product
     * @param products per-product type overrides keyed by lowercase product identifier
     *     ({@code [a-z0-9_-]+})
     * @throws IllegalArgumentException if any map, key, product key, or template is {@code null},
     *     invalid, duplicated after case-folding, or rejected by {@link ColumnTypeTemplates}
     */
    public ColumnTypeOverrides(Map<String, String> defaults, Map<String, Map<String, String>> products) {
        this.defaults = validateTypeMap(defaults);
        this.products = validateProducts(products);
    }

    private static Map<String, Map<String, @Untainted String>> validateProducts(@Nullable Map<String, Map<String, String>> products) {
        if (products == null) {
            throw new IllegalArgumentException("products must not be null.");
        }
        Map<String, Map<String, @Untainted String>> validatedProducts = new LinkedHashMap<>(products.size());
        for (Map.Entry<String, Map<String, String>> entry : products.entrySet()) {
            String productKey = normalizeProductKey(entry.getKey());
            if (validatedProducts.containsKey(productKey)) {
                throw new IllegalArgumentException("Duplicate column type override product key.");
            }
            validatedProducts.put(productKey, validateTypeMap(entry.getValue()));
        }
        return Collections.unmodifiableMap(validatedProducts);
    }

    /**
     * Returns the validated shared default overrides.
     *
     * @return immutable map of canonical type key to canonical template
     */
    public Map<String, @Untainted String> defaults() {
        return defaults;
    }

    /**
     * Returns the validated per-product overrides.
     *
     * @return immutable map of normalized product key to immutable type-override maps
     */
    public Map<String, Map<String, @Untainted String>> products() {
        return products;
    }

    /**
     * Returns whether neither shared defaults nor per-product overrides are configured.
     *
     * @return {@code true} when empty
     */
    public boolean isEmpty() {
        return defaults.isEmpty() && products.isEmpty();
    }

    /**
     * Applies matching overrides for {@code productKey} on top of {@code base}. Precedence is
     * product-specific override &gt; shared default &gt; {@code base}.
     *
     * @param productKey the product key (case-insensitive, matching {@code [a-z0-9_-]+})
     * @param base the base {@link ColumnTypes}
     * @return {@code base} unchanged if no overrides apply, or a {@link ConfiguredColumnTypes}
     * @throws NullPointerException if {@code base} is {@code null}
     * @throws IllegalArgumentException if {@code productKey} is {@code null} or invalid
     */
    public ColumnTypes applyTo(@Nullable String productKey, ColumnTypes base) {
        Objects.requireNonNull(base, "base");
        String normalizedProduct = normalizeProductKey(productKey);
        Map<String, @Untainted String> merged = mergeFor(normalizedProduct);
        if (merged.isEmpty()) {
            return base;
        }
        return new ConfiguredColumnTypes(base, merged, true);
    }

    /**
     * Applies overrides to a {@link SqlTarget}, using {@link SqlTarget#overrideKey()} when present
     * for product-specific lookup and falling back to shared {@link #defaults()} otherwise.
     *
     * @param target the base {@link SqlTarget}
     * @return {@code target} unchanged if no overrides apply, or a {@link ConfiguredSqlTarget}
     * @throws NullPointerException if {@code target} is {@code null}
     */
    public SqlTarget applyTo(SqlTarget target) {
        Objects.requireNonNull(target, "target");
        Optional<String> key = target.overrideKey();
        Map<String, @Untainted String> merged = key
                .map(value -> mergeFor(normalizeProductKey(value)))
                .orElse(defaults);
        if (merged.isEmpty()) {
            return target;
        }
        return new ConfiguredSqlTarget(target, new ConfiguredColumnTypes(target.columnTypes(), merged, true));
    }

    private Map<String, @Untainted String> mergeFor(String normalizedProduct) {
        Map<String, @Untainted String> specific = products.get(normalizedProduct);
        if (specific == null || specific.isEmpty()) {
            return defaults;
        }
        if (defaults.isEmpty()) {
            return specific;
        }
        Map<String, @Untainted String> merged = new LinkedHashMap<>(defaults);
        merged.putAll(specific);
        return Collections.unmodifiableMap(merged);
    }

    static Map<String, @Untainted String> validateTypeMap(@Nullable Map<String, String> entries) {
        if (entries == null) {
            throw new IllegalArgumentException("Column type override map must not be null.");
        }
        Map<String, @Untainted String> validated = new LinkedHashMap<>(entries.size());
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            String key = ColumnTypeTemplates.normalizeKey(entry.getKey());
            if (validated.containsKey(key)) {
                throw new IllegalArgumentException("Duplicate column type override key.");
            }
            @Untainted String template = ColumnTypeTemplates.validate(key, entry.getValue());
            validated.put(key, template);
        }
        return Collections.unmodifiableMap(validated);
    }

    /**
     * Validates and lowercases a product override key against {@code ^[a-z0-9_-]+$} without
     * echoing raw invalid input in exception messages.
     *
     * @param productKey the candidate product key
     * @return the normalized lowercase product key
     * @throws IllegalArgumentException if {@code productKey} is {@code null}, empty, or contains
     *     disallowed characters
     */
    public static String normalizeProductKey(@Nullable String productKey) {
        if (productKey == null || productKey.isEmpty()) {
            throw new IllegalArgumentException("Invalid column type override product key.");
        }
        String normalized = productKey.toLowerCase(Locale.ROOT);
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
            if (!ok) {
                throw new IllegalArgumentException("Invalid column type override product key.");
            }
        }
        return normalized;
    }
}
