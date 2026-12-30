// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import javax.sql.DataSource;

import org.springframework.aop.Advisor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * What a service method's {@code @Transactional} needs over the DataSource named {@code store}: the transaction manager and the {@code storeJdbc} JdbcClient whose failures
 * become {@code DatabaseException} reasons. The application imports it and registers an {@link AdvisedPackages} bean.
 */
@Configuration(proxyBeanMethods = false)
@EnableTransactionManagement(proxyTargetClass = true)
public class DatabaseTransactionConfiguration {
    /** Creates the transaction configuration. */
    public DatabaseTransactionConfiguration() {
    }
    /**
     * The settings of the application ({@code spring.transaction.default-timeout}, {@code spring.transaction.rollback-on-commit-failure}) reach this manager the way Boot gives them to its own:
     * through {@link TransactionManagerCustomizers}. A context that has none (no Boot) leaves Spring's defaults.
     */
    @Bean
    DatabaseTransactionManager transactionManager(@Qualifier("store") DataSource store, ObjectProvider<TransactionManagerCustomizers> customizers) {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(store);
        customizers.ifAvailable(available -> available.customize(manager));
        return manager;
    }

    @Bean(name = {"storeJdbcClient", "storeJdbc"})
    JdbcClient storeJdbcClient(@Qualifier("store") DataSource store) {
        JdbcTemplate template = new JdbcTemplate(store);
        template.setExceptionTranslator(SqlErrors.translator(store));
        return JdbcClient.create(template);
    }

    /**
     * The stores' repositories answer with the same reasons as {@code storeJdbc} ({@link DatabaseErrorAdvisor}). Static and with the DataSource behind a provider: the transaction's
     * auto proxy creator makes its infrastructure advisors before the other beans.
     */
    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static Advisor storeErrorTranslationAdvisor(@Qualifier("store") ObjectProvider<DataSource> store, AdvisedPackages packages) {
        return new DatabaseErrorAdvisor(store::getObject, packages);
    }

    @Bean
    DatabaseTransactionBinding storeTransactionBinding(@Qualifier("store") DataSource store) {
        return () -> TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.hasResource(store);
    }
}
