// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;

/**
 * Configuration properties bound from {@code commons.database.types} to customize SQL column type
 * templates globally ({@link #getDefaults()}) or per database product ({@link #getProducts()}).
 *
 * <p>All keys, product identifiers, and SQL type templates are validated fail-fast when
 * {@link #toOverrides()} constructs a {@link ColumnTypeOverrides} instance.
 */
@ConfigurationProperties(prefix = "commons.database.types")
public class CommonsDatabaseTypeProperties {
    private Map<String, String> defaults = new LinkedHashMap<>();
    private Map<String, Map<String, String>> products = new LinkedHashMap<>();

    /** Creates empty column type override properties. */
    public CommonsDatabaseTypeProperties() {
    }

    /**
     * Returns the shared default column type overrides applied to every target unless overridden
     * per product.
     *
     * @return mutable map of column type key to template string
     */
    public Map<String, String> getDefaults() {
        return defaults;
    }

    /**
     * Sets the shared default column type overrides.
     *
     * @param defaults map of column type key to template string
     */
    public void setDefaults(Map<String, String> defaults) {
        this.defaults = defaults;
    }

    /**
     * Returns the per-product column type overrides keyed by product identifier.
     *
     * @return mutable map of product identifier to column type override maps
     */
    public Map<String, Map<String, String>> getProducts() {
        return products;
    }

    /**
     * Sets the per-product column type overrides keyed by product identifier.
     *
     * @param products map of product identifier to column type override maps
     */
    public void setProducts(Map<String, Map<String, String>> products) {
        this.products = products;
    }

    /**
     * Converts and validates these properties into an immutable {@link ColumnTypeOverrides}
     * instance, failing fast if any map, key, product identifier, or template is invalid.
     *
     * @return the validated immutable {@link ColumnTypeOverrides}
     * @throws IllegalArgumentException if any configured map, key, product key, or template is
     *     {@code null}, invalid, duplicated after case-folding, or rejected by
     *     {@link ColumnTypeOverrides}
     */
    public ColumnTypeOverrides toOverrides() {
        return new ColumnTypeOverrides(defaults, products);
    }
}
