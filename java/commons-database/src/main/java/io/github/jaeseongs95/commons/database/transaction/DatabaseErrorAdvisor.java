// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.io.Serial;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;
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
 * Translates SQL-backed {@link DataAccessException} failures thrown from advised repositories and
 * services into the same {@code DatabaseException} reason codes produced by
 * {@link SqlErrors#translator(DataSource)} via {@link SqlErrors#ofRepository}.
 *
 * <p>Order: defaults to {@code Ordered.LOWEST_PRECEDENCE - 1000}, outside standard transaction
 * advice. A failure of {@code COMMIT} is already translated by {@link DatabaseTransactionManager},
 * and an existing {@code DatabaseException} passes through unchanged.
 */
final class DatabaseErrorAdvisor extends AbstractPointcutAdvisor {
    @Serial
    private static final long serialVersionUID = 1L;
    private static final int DEFAULT_ORDER = Ordered.LOWEST_PRECEDENCE - 1000;

    private final transient Pointcut pointcut;
    private final transient MethodInterceptor advice;

    /**
     * Creates an advisor with the default order ({@code Ordered.LOWEST_PRECEDENCE - 1000}).
     *
     * @param dataSource lazily queried on the first failure because advisors are constructed while
     *     the context registers bean post-processors
     * @param packages the package prefixes whose matching classes are advised
     */
    DatabaseErrorAdvisor(Supplier<DataSource> dataSource, AdvisedPackages packages) {
        this(dataSource, packages, DEFAULT_ORDER);
    }

    /**
     * Creates an advisor with an explicit order.
     *
     * @param dataSource lazily queried on the first failure because advisors are constructed while
     *     the context registers bean post-processors
     * @param packages the package prefixes whose matching classes are advised
     * @param order the advisor ordering value
     */
    DatabaseErrorAdvisor(Supplier<DataSource> dataSource, AdvisedPackages packages, int order) {
        Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(packages, "packages");
        setOrder(order);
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
                        current = SqlErrors.translator(dataSource.get());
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

    /** Public methods of repository classes and non-private methods of classes in service packages. */
    private static Pointcut pointcut(List<String> repositoryPackages, List<String> servicePackages) {
        if (repositoryPackages.isEmpty() && servicePackages.isEmpty()) {
            return new StaticMethodMatcherPointcut() {
                {
                    setClassFilter(_ -> false);
                }

                @Override
                public boolean matches(Method method, Class<?> targetClass) {
                    return false;
                }
            };
        }
        return new StaticMethodMatcherPointcut() {
            {
                setClassFilter(type -> startsWithAny(type, repositoryPackages) && AnnotatedElementUtils.hasAnnotation(type, Repository.class)
                        || startsWithAny(type, servicePackages)
                        && (AnnotatedElementUtils.hasAnnotation(type, Repository.class) || AnnotatedElementUtils.hasAnnotation(type, Service.class)));
            }

            @Override
            public boolean matches(Method method, Class<?> targetClass) {
                if (method.getDeclaringClass() == Object.class || method.isSynthetic() || method.isBridge()) {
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
