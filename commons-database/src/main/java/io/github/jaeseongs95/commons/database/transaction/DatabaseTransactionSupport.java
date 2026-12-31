// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.util.Objects;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.springframework.aop.Advisor;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Static factories for assembling {@code commons-database} transaction managers, exception-translating
 * {@link JdbcClient} instances, repository/service error-translation advisors, and transaction-binding
 * checks over any {@link DataSource} — including applications that configure multiple data sources.
 */
public final class DatabaseTransactionSupport {
    private DatabaseTransactionSupport() {
    }

    /**
     * Creates a {@link DatabaseTransactionManager} for {@code dataSource} using Spring's default
     * transaction settings.
     *
     * @param dataSource the data source managed by the transaction manager
     * @return a configured {@link DatabaseTransactionManager}
     * @throws NullPointerException if {@code dataSource} is {@code null}
     */
    public static DatabaseTransactionManager transactionManager(DataSource dataSource) {
        return transactionManager(dataSource, null);
    }

    /**
     * Creates a {@link DatabaseTransactionManager} for {@code dataSource} and applies optional
     * {@link TransactionManagerCustomizers} when non-null.
     *
     * @param dataSource the data source managed by the transaction manager
     * @param customizers optional Spring Boot transaction manager customizers, or {@code null} to skip
     * @return a configured {@link DatabaseTransactionManager}
     * @throws NullPointerException if {@code dataSource} is {@code null}
     */
    public static DatabaseTransactionManager transactionManager(
            DataSource dataSource,
            @Nullable TransactionManagerCustomizers customizers) {
        Objects.requireNonNull(dataSource, "dataSource");
        DatabaseTransactionManager manager = new DatabaseTransactionManager(dataSource);
        if (customizers != null) {
            customizers.customize(manager);
        }
        return manager;
    }

    /**
     * Creates a {@link JdbcClient} backed by {@code dataSource} whose SQL exceptions are translated
     * into {@code DatabaseException} instances via {@link SqlErrors#translator(DataSource)}.
     *
     * @param dataSource the data source backing the client
     * @return a configured {@link JdbcClient}
     * @throws NullPointerException if {@code dataSource} is {@code null}
     */
    public static JdbcClient jdbcClient(DataSource dataSource) {
        Objects.requireNonNull(dataSource, "dataSource");
        JdbcTemplate template = new JdbcTemplate(dataSource);
        template.setExceptionTranslator(SqlErrors.translator(dataSource));
        return JdbcClient.create(template);
    }

    /**
     * Creates an {@link Advisor} that translates repository and service {@code DataAccessException}
     * failures into {@code DatabaseException} instances for classes matching {@code packages}, using
     * the default order ({@code Ordered.LOWEST_PRECEDENCE - 1000}).
     *
     * @param dataSource supplier invoked lazily on first failure to obtain the {@link DataSource}
     * @param packages package prefixes to advise; {@link AdvisedPackages#EMPTY} creates a no-op advisor
     * @return the error-translation {@link Advisor}
     * @throws NullPointerException if {@code dataSource} or {@code packages} is {@code null}
     */
    public static Advisor errorTranslationAdvisor(Supplier<DataSource> dataSource, AdvisedPackages packages) {
        Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(packages, "packages");
        return new DatabaseErrorAdvisor(dataSource, packages);
    }

    /**
     * Creates an {@link Advisor} that translates repository and service {@code DataAccessException}
     * failures into {@code DatabaseException} instances for classes matching {@code packages}, with
     * an explicit advisor order.
     *
     * @param dataSource supplier invoked lazily on first failure to obtain the {@link DataSource}
     * @param packages package prefixes to advise; {@link AdvisedPackages#EMPTY} creates a no-op advisor
     * @param order the advisor ordering value (smaller values have higher precedence)
     * @return the error-translation {@link Advisor}
     * @throws NullPointerException if {@code dataSource} or {@code packages} is {@code null}
     */
    public static Advisor errorTranslationAdvisor(Supplier<DataSource> dataSource, AdvisedPackages packages, int order) {
        Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(packages, "packages");
        return new DatabaseErrorAdvisor(dataSource, packages, order);
    }

    /**
     * Creates a {@link DatabaseTransactionBinding} that reports whether the calling thread holds
     * an active transaction bound to {@code dataSource}.
     *
     * @param dataSource the data source whose resource binding is checked
     * @return a {@link DatabaseTransactionBinding} for {@code dataSource}
     * @throws NullPointerException if {@code dataSource} is {@code null}
     */
    public static DatabaseTransactionBinding transactionBinding(DataSource dataSource) {
        return DatabaseTransactionBinding.of(dataSource);
    }
}
