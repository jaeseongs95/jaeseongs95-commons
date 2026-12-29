// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

/**
 * Checks whether the caller's thread holds an active transaction bound to the store's database resource.
 * A store that only needs to know this does not have to reference {@code javax.sql.DataSource}.
 */
@FunctionalInterface
public interface DatabaseTransactionBinding {
    boolean isActive();
}
