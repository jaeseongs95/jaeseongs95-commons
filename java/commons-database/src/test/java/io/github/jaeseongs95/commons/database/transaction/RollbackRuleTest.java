// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Objects;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAttributeSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rollback rule of {@link DatabaseTransactionConfiguration}. */
@VeridgerKind("UNIT")
class RollbackRuleTest {
    interface Writes {
        @Transactional
        void write() throws IOException;
    }

    @Configuration(proxyBeanMethods = false)
    @Import(DatabaseTransactionConfiguration.class)
    static class Application {
        @Bean
        DataSource dataSource() {
            return new AbstractDataSource() {
                @Override
                public java.sql.Connection getConnection() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public java.sql.Connection getConnection(String username, String password) {
                    throw new UnsupportedOperationException();
                }
            };
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0349")
    void aCheckedExceptionRollsBack() throws NoSuchMethodException {
        try (var context = new AnnotationConfigApplicationContext(Application.class)) {
            var attribute = Objects.requireNonNull(context.getBean(TransactionAttributeSource.class).getTransactionAttribute(Writes.class.getMethod("write"), Writes.class));

            assertTrue(attribute.rollbackOn(new IOException()));
            assertTrue(attribute.rollbackOn(new Exception()));
            assertTrue(attribute.rollbackOn(new IllegalStateException()));
        }
    }
}
