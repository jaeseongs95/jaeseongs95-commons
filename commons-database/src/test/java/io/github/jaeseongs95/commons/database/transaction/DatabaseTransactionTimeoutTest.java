// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizationAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.TransactionDefinition;

/**
 * The time every transaction of the store has is the application's setting ({@code spring.transaction.default-timeout}), which Boot's {@code TransactionManagerCustomizers} sets on the
 * store's transaction manager; the manager itself holds no number. No connection is made: the manager is built over a data source that is never asked for one.
 */
class DatabaseTransactionTimeoutTest {
    /** A data source that fails when a connection is asked for: the manager is only built here. */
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

    /** The store's transaction manager as an assembly gets it, over the DataSource {@code store}. */
    @Configuration(proxyBeanMethods = false)
    @Import({TransactionManagerCustomizationAutoConfiguration.class, DatabaseTransactionConfiguration.class})
    static class Managed {
        @Bean
        DataSource store() {
            return new NoConnections();
        }

        @Bean
        static AdvisedPackages advisedPackages() {
            return new AdvisedPackages(List.of("com.example.store."), List.of());
        }
    }

    @Nested
    @SpringJUnitConfig(Managed.class)
    @TestPropertySource(properties = "spring.transaction.default-timeout=10s")
    @TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
    class TenSeconds {
        private final DatabaseTransactionManager manager;

        TenSeconds(DatabaseTransactionManager manager) {
            this.manager = manager;
        }

        @Test
        void theApplicationsSettingIsTheTimeOfTheStoresTransactions() {
            assertEquals(10, manager.getDefaultTimeout());
        }
    }

    @Nested
    @SpringJUnitConfig(Managed.class)
    @TestPropertySource(properties = "spring.transaction.default-timeout=3s")
    @TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
    class ThreeSeconds {
        private final DatabaseTransactionManager manager;

        ThreeSeconds(DatabaseTransactionManager manager) {
            this.manager = manager;
        }

        @Test
        void theApplicationsSettingIsTheTimeOfTheStoresTransactions() {
            assertEquals(3, manager.getDefaultTimeout());
        }
    }

    @Nested
    @SpringJUnitConfig(Managed.class)
    @TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
    class NoSetting {
        private final DatabaseTransactionManager manager;

        NoSetting(DatabaseTransactionManager manager) {
            this.manager = manager;
        }

        @Test
        void theManagerHasNoTimeOfItsOwnWhenTheApplicationSetsNone() {
            assertEquals(TransactionDefinition.TIMEOUT_DEFAULT, manager.getDefaultTimeout());
            assertEquals(TransactionDefinition.TIMEOUT_DEFAULT, new DatabaseTransactionManager(new NoConnections()).getDefaultTimeout());
        }
    }
}
