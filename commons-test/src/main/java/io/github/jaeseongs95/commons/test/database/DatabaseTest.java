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
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * A test class that runs on the database the person running it names ({@link TestDatabase}): tagged {@code business-db}, which a build leaves out of the tasks that have no
 * database and runs in those that have one, and started from the business schemas as a migration leaves them
 * ({@link TestDatabase#prepare()}). Every test starts from empty business tables
 * ({@link TestDatabase#clearData()}), so the counts and capacity limits of the service as a whole are never another test's. The class does not skip when the
 * database is missing; it fails.
 */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Tag("business-db")
@ExtendWith(DatabaseTest.Fresh.class)
public @interface DatabaseTest {
    /** Prepares the business schemas before the first test of the class and empties the business tables before each test. */
    final class Fresh implements BeforeAllCallback, BeforeEachCallback {
        /** Creates the JUnit callback instance. */
        public Fresh() {
        }
        @Override
        public void beforeAll(ExtensionContext context) throws Exception {
            TestDatabase.prepare();
        }

        @Override
        public void beforeEach(ExtensionContext context) throws Exception {
            TestDatabase.clearData();
        }
    }
}
