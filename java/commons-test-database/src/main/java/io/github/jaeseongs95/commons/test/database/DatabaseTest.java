// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * A test class that runs on the database the person running it names: tagged {@code database}, which a build leaves out of the tasks that have no database and runs in those that have
 * one. Its methods take a {@link DatabaseLease} parameter ({@link TestDatabaseExtension}). The class does not skip when the database is missing; it fails.
 */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Tag("database")
@ExtendWith(TestDatabaseExtension.class)
public @interface DatabaseTest {
}
