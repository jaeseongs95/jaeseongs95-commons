// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.io.Serial;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.aopalliance.aop.Advice;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.jspecify.annotations.Nullable;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.support.SQLExceptionTranslator;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;

/**
 * Keeps the error contract of the stores where a store calls a repository: a repository's failure is translated by Spring's default translator, and around the methods of
 * the classes of the {@link AdvisedPackages} this advice gives it the reason the {@code storeJdbc} JdbcClient gives the same failure ({@link SqlErrors#ofRepository}).
 *
 * <p>Order: outside the transaction advice. A failure of COMMIT is already the store's own ({@link DatabaseTransactionManager}), and a {@code DatabaseException} passes
 * unchanged, so this advice adds no second translation; outside the transaction it also sees what a transactional store method lets out, after the rollback rules saw what
 * was thrown inside.
 */
final class DatabaseErrorAdvisor extends AbstractPointcutAdvisor {
    @Serial
    private static final long serialVersionUID = 1L;
    private final transient Pointcut pointcut;
    private final transient MethodInterceptor advice;

    /**
     * @param store the DataSource {@code store}, asked for at the first failure: an advisor is made while the context registers its post-processors.
     * @param packages the classes whose methods are advised
     */
    DatabaseErrorAdvisor(Supplier<DataSource> store, AdvisedPackages packages) {
        setOrder(Ordered.LOWEST_PRECEDENCE - 1000);
        this.pointcut = pointcut(packages.repositoryPackages(), packages.servicePackages());
        this.advice = new MethodInterceptor() {
            private volatile @Nullable SQLExceptionTranslator translator;

            @Override
            public @Nullable Object invoke(MethodInvocation invocation) throws Throwable {
                try {
                    return invocation.proceed();
                } catch (DataAccessException failure) {
                    SQLExceptionTranslator current = translator;
                    if (current == null) {
                        current = SqlErrors.translator(store.get());
                        translator = current;
                    }
                    DataAccessException translated = SqlErrors.ofRepository(failure, current);
                    if (translated == failure) {
                        throw failure;
                    }
                    throw translated;
                }
            }
        };
    }

    /** The public methods of the repository classes, and every method that is not private of the classes of the service packages. */
    private static Pointcut pointcut(List<String> repositoryPackages, List<String> servicePackages) {
        return new StaticMethodMatcherPointcut() {
            {
                setClassFilter(type -> startsWithAny(type, repositoryPackages) && AnnotatedElementUtils.hasAnnotation(type, Repository.class)
                        || startsWithAny(type, servicePackages)
                        && (AnnotatedElementUtils.hasAnnotation(type, Repository.class) || AnnotatedElementUtils.hasAnnotation(type, Service.class)));
            }

            @Override
            public boolean matches(Method method, Class<?> targetClass) {
                if (method.getDeclaringClass() == Object.class) {
                    return false;
                }
                if (startsWithAny(targetClass, servicePackages)) {
                    return !Modifier.isPrivate(method.getModifiers());
                }
                return Modifier.isPublic(method.getModifiers());
            }
        };
    }

    private static boolean startsWithAny(Class<?> type, List<String> prefixes) {
        return prefixes.stream().anyMatch(type.getName()::startsWith);
    }

    @Override
    public Pointcut getPointcut() {
        return pointcut;
    }

    @Override
    public Advice getAdvice() {
        return advice;
    }
}
