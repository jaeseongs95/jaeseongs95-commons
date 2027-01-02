// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

/**
 * Tests on a real database: a database of its own for each test ({@link io.github.jaeseongs95.commons.test.database.DatabaseLease}) and the ways a test makes two transactions overlap.
 * The product says what is its own (the schema, the migrations, the settings' names) by a {@link io.github.jaeseongs95.commons.test.database.TestDatabaseProfile}.
 */
@NullMarked
package io.github.jaeseongs95.commons.test.database;

import org.jspecify.annotations.NullMarked;
