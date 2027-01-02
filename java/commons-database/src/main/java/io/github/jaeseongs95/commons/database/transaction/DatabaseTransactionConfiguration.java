// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import javax.sql.DataSource;

import org.springframework.aop.Advisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.RollbackOn;

/**
 * Default Spring transaction configuration over the application's primary {@link DataSource}:
 * registers the {@code transactionManager}, {@code databaseJdbcClient},
 * {@code databaseErrorTranslationAdvisor}, and {@code databaseTransactionBinding} beans by
 * delegating to {@link DatabaseTransactionSupport}. An application may optionally register an
 * {@link AdvisedPackages} bean; when absent, the error-translation advisor is a no-op.
 *
 * <p>A transaction is rolled back on every exception, checked ones too ({@code rollbackOn = ALL_EXCEPTIONS}): a method that fails leaves nothing behind.
 *
 * <p>A {@code @Transactional} method that no proxy would intercept fails the start of the application, naming it.
 *
 * <p>Proxy mode note: {@code @EnableTransactionManagement} leaves Spring's default proxy mode
 * intact (no forced {@code proxyTargetClass = true}). In plain Spring without class-based proxying,
 * beans implementing an interface are wrapped with a JDK dynamic proxy, so non-public methods on
 * an interface-implementing {@code @Service} class are not intercepted by transaction or
 * error-translation advice. Applications that need advice on package-private or protected methods
 * of such beans must enable class-based proxying explicitly. Spring Boot's AOP auto-configuration does so by default ({@code spring.aop.proxy-target-class}); without it,
 * register a {@code BeanDefinitionRegistryPostProcessor} that calls {@code AopConfigUtils.forceAutoProxyCreatorToUseClassProxying(registry)}. A second
 * {@code @EnableTransactionManagement} on the application's side is not the way: which of the two attribute sets applies is not defined.
 */
@Configuration(proxyBeanMethods = false)
@EnableTransactionManagement(rollbackOn = RollbackOn.ALL_EXCEPTIONS)
public class DatabaseTransactionConfiguration {
    /** Creates the transaction configuration. */
    public DatabaseTransactionConfiguration() {
    }

    /** Static, so that it is made before the beans it looks at. */
    @Bean
    static TransactionalVisibilityCheck transactionalVisibilityCheck() {
        return new TransactionalVisibilityCheck();
    }

    /**
     * Application settings ({@code spring.transaction.default-timeout},
     * {@code spring.transaction.rollback-on-commit-failure}) reach this manager through
     * {@link TransactionManagerCustomizers} when available. A context without customizers leaves
     * Spring's defaults.
     *
     * @param dataSource the primary {@link DataSource}
     * @param customizers optional Spring Boot transaction manager customizers
     * @return the configured {@link DatabaseTransactionManager}
     */
    @Bean
    DatabaseTransactionManager transactionManager(
            ObjectProvider<DataSource> dataSource,
            ObjectProvider<TransactionManagerCustomizers> customizers) {
        return DatabaseTransactionSupport.transactionManager(dataSource.getObject(), customizers.getIfAvailable());
    }

    /**
     * Creates a {@link JdbcClient} over the primary {@link DataSource} whose SQL failures are
     * translated into {@code DatabaseException} instances.
     *
     * @param dataSource the primary {@link DataSource}
     * @return the configured {@link JdbcClient}
     */
    @Bean
    JdbcClient databaseJdbcClient(ObjectProvider<DataSource> dataSource) {
        return DatabaseTransactionSupport.jdbcClient(dataSource.getObject());
    }

    /**
     * Advises repositories and services declared in {@link AdvisedPackages} so SQL-backed failures
     * carry the same {@code DatabaseException} reason codes as {@code databaseJdbcClient}. When no
     * {@link AdvisedPackages} bean is registered, defaults to {@link AdvisedPackages#EMPTY} (no-op).
     * Static and backed by {@link ObjectProvider} so infrastructure advisors can be created before
     * regular beans.
     *
     * @param dataSource lazy provider for the primary {@link DataSource}
     * @param packages optional {@link AdvisedPackages} bean
     * @return the infrastructure error-translation {@link Advisor}
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static Advisor databaseErrorTranslationAdvisor(
            ObjectProvider<DataSource> dataSource,
            ObjectProvider<AdvisedPackages> packages) {
        return DatabaseTransactionSupport.errorTranslationAdvisor(
                dataSource::getObject,
                packages.getIfAvailable(() -> AdvisedPackages.EMPTY));
    }

    /**
     * Creates a {@link DatabaseTransactionBinding} for the primary {@link DataSource}.
     *
     * @param dataSource the primary {@link DataSource}
     * @return the transaction binding checker
     */
    @Bean
    DatabaseTransactionBinding databaseTransactionBinding(ObjectProvider<DataSource> dataSource) {
        return DatabaseTransactionSupport.transactionBinding(dataSource.getObject());
    }
}
