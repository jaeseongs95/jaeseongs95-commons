// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.transaction.annotation.Transactional;
import org.veridger.adapter.junit5.VeridgerKind;

/** A {@code @Transactional} method that no proxy would intercept fails the start. */
@VeridgerKind("UNIT")
class TransactionalVisibilityTest {
    interface Writing {
        void write();
    }

    static class BehindAnInterface implements Writing {
        @Override
        @Transactional
        public void write() {
        }

        @Transactional
        void unseen() {
        }
    }

    static class Private {
        @Transactional
        private void unseen() {
        }
    }

    static class ByClass {
        @Transactional
        void seen() {
        }
    }

    static class PublicOnly implements Writing {
        @Override
        @Transactional
        public void write() {
        }
    }

    private static void start(Class<?> service) {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DataSource.class, () -> new AbstractDataSource() {
                @Override
                public java.sql.Connection getConnection() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public java.sql.Connection getConnection(String username, String password) {
                    throw new UnsupportedOperationException();
                }
            });
            context.register(DatabaseTransactionConfiguration.class, service);
            context.refresh();
        }
    }

    // TODO-CASE 인터페이스 프록시에서 공개가 아닌 @Transactional과 private @Transactional은 시작 실패
    @Test
    void aMethodThatNoProxyInterceptsFailsTheStart() {
        for (Class<?> service : new Class<?>[] {BehindAnInterface.class, Private.class}) {
            BeanCreationException failure = assertThrows(BeanCreationException.class, () -> start(service));

            assertTrue(failure.getMessage().contains(service.getName() + ".unseen"), failure.getMessage());
        }
    }

    // TODO-CASE 클래스 프록시의 package 메서드와 인터페이스의 공개 메서드는 시작함
    @Test
    void aMethodThatIsInterceptedStarts() {
        assertDoesNotThrow(() -> start(ByClass.class));
        assertDoesNotThrow(() -> start(PublicOnly.class));
    }
}
