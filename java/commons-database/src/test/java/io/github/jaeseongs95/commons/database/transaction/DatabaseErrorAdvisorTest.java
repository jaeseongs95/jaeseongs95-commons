// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.aop.Pointcut;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** Cases: {@link DatabaseErrorAdvisor} excludes {@link Object} methods in both repository and service packages and translates SQL-backed repository failures. */
@VeridgerKind("UNIT")
class DatabaseErrorAdvisorTest {
    @Repository
    abstract static class SampleRepository {
        public abstract void save();

        abstract void helper();
    }

    @Service
    abstract static class SampleService {
        public abstract void run();

        abstract void internal();

        private void hidden() {
        }
    }

    abstract static class PlainClass {
        public abstract void run();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0878")
    void pointcutMatchesExpectedMethodsAndExcludesObjectMethodsInBothPackages() throws NoSuchMethodException {
        String repoPrefix = SampleRepository.class.getName();
        String servicePrefix = SampleService.class.getName();
        DatabaseErrorAdvisor advisor = new DatabaseErrorAdvisor(() -> mock(DataSource.class),
                new AdvisedPackages(List.of(repoPrefix), List.of(servicePrefix)));
        Pointcut pointcut = advisor.getPointcut();

        Method toString = Object.class.getMethod("toString");
        Method hashCode = Object.class.getMethod("hashCode");
        Method equals = Object.class.getMethod("equals", Object.class);

        assertTrue(pointcut.getClassFilter().matches(SampleRepository.class));
        assertTrue(pointcut.getMethodMatcher().matches(SampleRepository.class.getMethod("save"), SampleRepository.class));
        assertFalse(pointcut.getMethodMatcher().matches(SampleRepository.class.getDeclaredMethod("helper"), SampleRepository.class));
        assertFalse(pointcut.getMethodMatcher().matches(toString, SampleRepository.class));
        assertFalse(pointcut.getMethodMatcher().matches(hashCode, SampleRepository.class));
        assertFalse(pointcut.getMethodMatcher().matches(equals, SampleRepository.class));

        assertTrue(pointcut.getClassFilter().matches(SampleService.class));
        assertTrue(pointcut.getMethodMatcher().matches(SampleService.class.getMethod("run"), SampleService.class));
        assertTrue(pointcut.getMethodMatcher().matches(SampleService.class.getDeclaredMethod("internal"), SampleService.class));
        assertFalse(pointcut.getMethodMatcher().matches(SampleService.class.getDeclaredMethod("hidden"), SampleService.class));
        assertFalse(pointcut.getMethodMatcher().matches(toString, SampleService.class));
        assertFalse(pointcut.getMethodMatcher().matches(hashCode, SampleService.class));
        assertFalse(pointcut.getMethodMatcher().matches(equals, SampleService.class));

        assertFalse(pointcut.getClassFilter().matches(PlainClass.class));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0879")
    void adviceTranslatesSqlBackedFailuresAndPassesThroughNonSqlFailures() throws Throwable {
        DataSource dataSource = mock(DataSource.class);
        DatabaseErrorAdvisor advisor = new DatabaseErrorAdvisor(() -> dataSource, new AdvisedPackages(List.of(), List.of()));
        MethodInterceptor interceptor = (MethodInterceptor) advisor.getAdvice();

        MethodInvocation sqlFailure = mock(MethodInvocation.class);
        when(sqlFailure.proceed()).thenThrow(new DataAccessResourceFailureException("wrapped", new SQLException("dup", "23505")));
        DatabaseException translated = assertThrows(DatabaseException.class, () -> interceptor.invoke(sqlFailure));
        assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, translated.code());

        MethodInvocation sizeFailure = mock(MethodInvocation.class);
        IncorrectResultSizeDataAccessException noSql = new IncorrectResultSizeDataAccessException(1);
        when(sizeFailure.proceed()).thenThrow(noSql);
        assertSame(noSql, assertThrows(IncorrectResultSizeDataAccessException.class, () -> interceptor.invoke(sizeFailure)));

        MethodInvocation alreadyStore = mock(MethodInvocation.class);
        DatabaseException existing = new DatabaseException(DatabaseFailure.STORE_PREPARING, "preparing");
        when(alreadyStore.proceed()).thenThrow(existing);
        assertSame(existing, assertThrows(DatabaseException.class, () -> interceptor.invoke(alreadyStore)));
    }
}
