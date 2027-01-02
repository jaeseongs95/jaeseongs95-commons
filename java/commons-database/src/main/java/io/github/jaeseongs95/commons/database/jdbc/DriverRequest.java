// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * What a driver is loaded from.
 *
 * @param jars the jars of the driver, in the order of the class path
 * @param driverClassName the class of the driver, or {@code null} to take the {@code java.sql.Driver} service of the jars that takes the URL
 * @param url the JDBC URL the driver must take
 */
public record DriverRequest(List<PinnedJar> jars, @Nullable String driverClassName, String url) {
    /** Copies the list. */
    public DriverRequest {
        jars = List.copyOf(jars);
    }
}
