// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import org.jspecify.annotations.NullMarked;

import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.test.database.DefaultTestDatabaseProfile;

/** The database of this module's database tests, found through {@code META-INF/services}: the default profile with the pools the dialects' tests need. */
@NullMarked
public final class CommonsTestDatabaseProfile extends DefaultTestDatabaseProfile {
    /** An empty text is NULL on every product of a run: the dialects' tests of it read the pool. */
    @Override
    public DataSourceFactory.PoolOptions poolOptions() {
        return DataSourceFactory.PoolOptions.defaults().withEmptyTextAsNull(true);
    }

    /** The tests that hold a connection of the pool while they run two calls on it need more than the default. */
    @Override
    public int poolSize() {
        return 6;
    }
}
