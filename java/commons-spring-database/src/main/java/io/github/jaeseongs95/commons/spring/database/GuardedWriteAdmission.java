// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.io.Serial;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import lombok.extern.slf4j.Slf4j;
import org.aopalliance.aop.Advice;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.jspecify.annotations.Nullable;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Role;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.ResourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/**
 * The turns of {@link GuardedWrite}, as {@link EnableGuardedWrites} describes them. Registered by that annotation alone: a bean method of an application would not give the
 * advisor the infrastructure role, and Spring's infrastructure auto-proxy creator passes such an advisor over without a word.
 */
@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
@Slf4j
final class GuardedWriteAdmission extends AbstractPointcutAdvisor implements BeanFactoryAware, SmartInitializingSingleton {
    @Serial
    private static final long serialVersionUID = 1L;
    /** Backward-compatible fallback bean name when no unique transaction manager is resolved. */
    private static final String DEFAULT_TRANSACTION_MANAGER = "transactionManager";

    private final transient Pointcut pointcut = AnnotationMatchingPointcut.forMethodAnnotation(GuardedWrite.class);
    private final transient MethodInterceptor advice = this::admit;
    /** Whether the current thread has its turn: a guarded method it calls does not wait again. */
    private final transient ThreadLocal<@Nullable Boolean> admitted = new ThreadLocal<>();
    private transient volatile @Nullable Turns turns;
    private transient @Nullable BeanFactory beans;

    /**
     * The turns and how long one call waits for one, made at the first call from the settings of the context.
     *
     * @param resource what the guarded transaction manager binds to the thread while its transaction is open, or null when the context has no such manager (then any open
     *        transaction counts as guarded)
     */
    private record Turns(Semaphore semaphore, long waitNanos, @Nullable Object resource) {
    }

    GuardedWriteAdmission() {
        setOrder(GuardedWrite.ORDER);
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) {
        this.beans = beanFactory;
    }

    /** A context without the settings of the turns does not start: the wait for a turn has no default. */
    @Override
    public void afterSingletonsInstantiated() {
        properties();
    }

    @Override
    public Pointcut getPointcut() {
        return pointcut;
    }

    @Override
    public Advice getAdvice() {
        return advice;
    }

    private @Nullable Object admit(MethodInvocation invocation) throws Throwable {
        if (Boolean.TRUE.equals(admitted.get())) {
            return invocation.proceed();
        }
        admitted.remove();
        Turns current = turns();
        if (inGuardedTransaction(current)) {
            LOG.debug("{} joins an active transaction for the guarded resource; skipping admission wait", invocation.getMethod());
            return invocation.proceed();
        }
        waitForTurn(current, invocation);
        admitted.set(Boolean.TRUE);
        try {
            return invocation.proceed();
        } finally {
            admitted.remove();
            current.semaphore().release();
        }
    }

    private static boolean inGuardedTransaction(Turns current) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return false;
        }
        Object resource = current.resource();
        return resource == null || TransactionSynchronizationManager.hasResource(resource);
    }

    private static void waitForTurn(Turns current, MethodInvocation invocation) {
        boolean given;
        try {
            given = current.semaphore().tryAcquire(current.waitNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new DatabaseException(DatabaseFailure.STORE_TIMEOUT, "Interrupted while waiting for a guarded write turn.", interrupted);
        }
        if (!given) {
            LOG.warn("{} timed out waiting for a guarded write turn", invocation.getMethod().getName());
            throw new DatabaseException(DatabaseFailure.STORE_TIMEOUT, "Timed out waiting for a guarded write turn.");
        }
    }

    private Turns turns() {
        Turns made = turns;
        if (made == null) {
            synchronized (this) {
                made = turns;
                if (made == null) {
                    GuardedWriteProperties properties = properties();
                    PlatformTransactionManager manager = transactionManager(properties);
                    // TimeUnit.convert saturates, so a very long wait does not overflow.
                    made = new Turns(new Semaphore(properties.permits(), true), TimeUnit.NANOSECONDS.convert(properties.maxWait()), resource(manager));
                    turns = made;
                }
            }
        }
        return made;
    }

    private GuardedWriteProperties properties() {
        return beans().getBean(GuardedWriteProperties.class);
    }

    private BeanFactory beans() {
        return Objects.requireNonNull(beans, "The advisor is not a bean of a context.");
    }

    private @Nullable PlatformTransactionManager transactionManager(GuardedWriteProperties properties) {
        BeanFactory factory = beans();
        String beanName = properties.transactionManagerBeanName();
        if (beanName != null) {
            return factory.getBean(beanName, PlatformTransactionManager.class);
        }
        PlatformTransactionManager unique = factory.getBeanProvider(PlatformTransactionManager.class).getIfUnique();
        if (unique != null) {
            return unique;
        }
        if (factory.containsBean(DEFAULT_TRANSACTION_MANAGER)
                && factory.isTypeMatch(DEFAULT_TRANSACTION_MANAGER, PlatformTransactionManager.class)) {
            return factory.getBean(DEFAULT_TRANSACTION_MANAGER, PlatformTransactionManager.class);
        }
        int count = factory instanceof ListableBeanFactory listable
                ? BeanFactoryUtils.beanNamesForTypeIncludingAncestors(listable, PlatformTransactionManager.class).length
                : (int) factory.getBeanProvider(PlatformTransactionManager.class).stream().limit(2).count();
        if (count > 1) {
            throw new NoUniqueBeanDefinitionException(
                    PlatformTransactionManager.class,
                    count,
                    "Multiple PlatformTransactionManager beans found; mark one @Primary or configure GuardedWriteProperties.transactionManagerBeanName().");
        }
        return null;
    }

    private static @Nullable Object resource(@Nullable PlatformTransactionManager manager) {
        return manager instanceof ResourceTransactionManager resourceManager ? resourceManager.getResourceFactory() : null;
    }
}
