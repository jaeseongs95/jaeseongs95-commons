// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** Unit tests for {@link DatabaseTransactionConfiguration}, {@link DatabaseTransactionSupport}, {@link AdvisedPackages}, and proxy boundaries. */
@VeridgerKind("UNIT")
class DatabaseTransactionSupportTest {
    private static final class NoConnections extends AbstractDataSource {
        @Override
        public Connection getConnection() throws SQLException {
            throw new SQLException("no connection in this test");
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            throw new SQLException("no connection in this test");
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(DatabaseTransactionConfiguration.class)
    static class PrimaryOnlyConfig {
        @Bean
        DataSource primaryDataSource() {
            return new NoConnections();
        }
    }

    interface GreetingService {
        void publicCall();
    }

    @Service
    static class GreetingServiceImpl implements GreetingService {
        @Override
        public void publicCall() {
            throw new DataAccessResourceFailureException("dup", new SQLException("dup", "23505"));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(DatabaseTransactionConfiguration.class)
    static class JdkProxyBoundaryConfig {
        @Bean
        DataSource primaryDataSource() {
            return new NoConnections();
        }

        @Bean
        static AdvisedPackages advisedPackages() {
            return new AdvisedPackages(List.of(), List.of(GreetingServiceImpl.class.getName()));
        }

        @Bean
        GreetingService greetingService() {
            return new GreetingServiceImpl();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0029")
    void assemblesPrimaryDataSourceWithoutQualifierAndWithoutAdvisedPackages() {
        try (var context = new AnnotationConfigApplicationContext(PrimaryOnlyConfig.class)) {
            assertNotNull(context.getBean("transactionManager", DatabaseTransactionManager.class));
            assertNotNull(context.getBean("databaseJdbcClient", JdbcClient.class));
            Advisor advisor = context.getBean("databaseErrorTranslationAdvisor", Advisor.class);
            DatabaseTransactionBinding binding = context.getBean("databaseTransactionBinding", DatabaseTransactionBinding.class);
            assertFalse(binding.isActive());
            assertInstanceOf(DatabaseErrorAdvisor.class, advisor);
            assertFalse(((DatabaseErrorAdvisor) advisor).getPointcut().getClassFilter().matches(GreetingServiceImpl.class));
        }
    }

    @Test
    void supportsMultipleIndependentDataSourcesAndCustomOrder() {
        DataSource first = mock(DataSource.class);
        DataSource second = mock(DataSource.class);

        DatabaseTransactionManager firstTx = DatabaseTransactionSupport.transactionManager(first);
        DatabaseTransactionManager secondTx = DatabaseTransactionSupport.transactionManager(second, null);
        assertNotSame(firstTx, secondTx);

        JdbcClient firstClient = DatabaseTransactionSupport.jdbcClient(first);
        JdbcClient secondClient = DatabaseTransactionSupport.jdbcClient(second);
        assertNotSame(firstClient, secondClient);

        DatabaseTransactionBinding firstBinding = DatabaseTransactionSupport.transactionBinding(first);
        DatabaseTransactionBinding secondBinding = DatabaseTransactionSupport.transactionBinding(second);
        assertFalse(firstBinding.isActive());
        assertFalse(secondBinding.isActive());

        Advisor defaultAdvisor = DatabaseTransactionSupport.errorTranslationAdvisor(() -> first, AdvisedPackages.EMPTY);
        Advisor customAdvisor = DatabaseTransactionSupport.errorTranslationAdvisor(() -> second, AdvisedPackages.EMPTY, 42);
        assertEquals(Ordered.LOWEST_PRECEDENCE - 1000, ((DatabaseErrorAdvisor) defaultAdvisor).getOrder());
        assertEquals(42, ((DatabaseErrorAdvisor) customAdvisor).getOrder());
    }

    @Test
    void rejectsNullEmptyAndBlankAdvisedPackagePrefixes() {
        assertThrows(IllegalArgumentException.class, () -> new AdvisedPackages(nullStrings(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AdvisedPackages(List.of(), nullStrings()));
        assertThrows(IllegalArgumentException.class, () -> new AdvisedPackages(List.of(""), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AdvisedPackages(List.of("   "), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AdvisedPackages(List.of(), listWithNull()));
        assertThrows(IllegalArgumentException.class, () -> new AdvisedPackages(List.of(), List.of("\t")));
    }

    private static List<String> nullStrings() {
        return new java.util.concurrent.atomic.AtomicReference<List<String>>().get();
    }

    private static List<String> listWithNull() {
        return java.util.Collections.singletonList(new java.util.concurrent.atomic.AtomicReference<String>().get());
    }

    @Test
    void plainSpringUsesJdkDynamicProxyForInterfaceImplementingService() {
        try (var context = new AnnotationConfigApplicationContext(JdkProxyBoundaryConfig.class)) {
            GreetingService service = context.getBean(GreetingService.class);
            assertTrue(AopUtils.isJdkDynamicProxy(service));
            DatabaseException translated = assertThrows(DatabaseException.class, service::publicCall);
            assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, translated.code());
            assertFalse(service instanceof GreetingServiceImpl);
        }
    }

    @Test
    void pointcutExcludesSyntheticAndBridgeMethods() throws NoSuchMethodException {
        interface GenericRepo<T> {
            void save(T value);
        }

        @org.springframework.stereotype.Repository
        class ConcreteRepo implements GenericRepo<String> {
            @Override
            public void save(String value) {
            }
        }

        DatabaseErrorAdvisor advisor = new DatabaseErrorAdvisor(
                () -> mock(DataSource.class),
                new AdvisedPackages(List.of(ConcreteRepo.class.getPackageName() + "."), List.of()));
        Method bridge = ConcreteRepo.class.getMethod("save", Object.class);
        assertTrue(bridge.isBridge() || bridge.isSynthetic());
        assertFalse(advisor.getPointcut().getMethodMatcher().matches(bridge, ConcreteRepo.class));
        assertTrue(advisor.getPointcut().getMethodMatcher().matches(ConcreteRepo.class.getMethod("save", String.class), ConcreteRepo.class));

        DatabaseTransactionManager tx = DatabaseTransactionSupport.transactionManager(new NoConnections());
        assertSame(tx, new TransactionTemplate(tx).getTransactionManager());
    }

    @Configuration(proxyBeanMethods = false)
    @Import(DatabaseTransactionConfiguration.class)
    static class ZeroDataSourceConfig {
    }

    @Configuration(proxyBeanMethods = false)
    @Import(DatabaseTransactionConfiguration.class)
    static class TwoPrimaryDataSourceConfig {
        @Bean
        @org.springframework.context.annotation.Primary
        DataSource firstPrimary() {
            return new NoConnections();
        }

        @Bean
        @org.springframework.context.annotation.Primary
        DataSource secondPrimary() {
            return new NoConnections();
        }
    }

    @Test
    void failsFastWithZeroOrTwoPrimaryDataSources() {
        assertThrows(org.springframework.beans.BeansException.class, () -> {
            try (var ctx = new AnnotationConfigApplicationContext(ZeroDataSourceConfig.class)) {
                ctx.getBean("transactionManager");
            }
        });
        assertThrows(org.springframework.beans.BeansException.class, () -> {
            try (var ctx = new AnnotationConfigApplicationContext(TwoPrimaryDataSourceConfig.class)) {
                ctx.getBean("transactionManager");
            }
        });
    }
}
