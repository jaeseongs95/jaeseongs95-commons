// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;

/**
 * Gives a test method (and its {@code @BeforeEach} and {@code @AfterEach} methods) a {@link DatabaseLease} parameter: one lease for each test, closed when the test ends. Register it
 * with {@link DatabaseTest}.
 */
public final class TestDatabaseExtension implements ParameterResolver {
    private static final Namespace NAMESPACE = Namespace.create(TestDatabaseExtension.class);

    /** The engine instantiates the extension; it holds nothing of its own. */
    public TestDatabaseExtension() {
    }

    @Override
    public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return parameterContext.getParameter().getType() == DatabaseLease.class;
    }

    @Override
    public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        if (extensionContext.getTestMethod().isEmpty()) {
            throw new ParameterResolutionException("a database lease belongs to one test: take it in a test, @BeforeEach or @AfterEach method");
        }
        // The store of the test's context closes what is AutoCloseable when the test ends.
        return extensionContext.getStore(NAMESPACE).computeIfAbsent(DatabaseLease.class, _ -> TestDatabases.shared().newDatabase(), DatabaseLease.class);
    }
}
