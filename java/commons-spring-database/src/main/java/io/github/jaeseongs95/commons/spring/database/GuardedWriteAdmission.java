// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.io.Serial;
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
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.ResourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/**
 * Back-pressure in front of the connection pool for {@link GuardedWrite} transactions. Those
 * transactions serialize on a shared lock row in the database, so waiting for that row while
 * holding a pooled connection can exhaust a small pool. A guarded method therefore acquires a
 * process-local turn here before opening its transaction, so at most
 * {@link GuardedWriteProperties#permits()} guarded transactions hold a connection at once.
 *
 * <p>This advisor does not replace database locking: the shared lock row still orders writes across
 * processes. The wait for a turn is bounded by the default timeout of the guarded transaction
 * manager ({@code spring.transaction.default-timeout}), failing with
 * {@link DatabaseFailure#STORE_TIMEOUT} on expiration. Because the transaction timeout starts only
 * after a turn is acquired, total wait time can reach roughly twice that timeout when both queues
 * are saturated.
 *
 * <p>Two rules prevent wait cycles. A re-entrant call that already holds a turn on the current
 * thread proceeds immediately. A call made inside an already active transaction for the guarded
 * resource also proceeds immediately because that transaction may already hold locks needed by the
 * current turn holder. Transactions bound to another transaction manager wait normally.
 *
 * <p>The transaction manager is resolved from
 * {@link GuardedWriteProperties#transactionManagerBeanName()} when specified; otherwise a unique
 * {@link PlatformTransactionManager} bean is preferred, falling back to the bean named
 * {@code "transactionManager"} for backward compatibility. If multiple managers exist without a
 * {@code @Primary} bean, an explicit {@code transactionManagerBeanName}, or a bean named
 * {@code "transactionManager"}, resolution fails fast with {@link NoUniqueBeanDefinitionException}.
 *
 * <p>This advisor is not component-scanned automatically; consumers register it explicitly via
 * {@code @Bean} or {@code @Import}. Its order places it outside Spring's transaction interceptor
 * and inside advisors of higher precedence.
 */
@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
@Slf4j
public final class GuardedWriteAdmission extends AbstractPointcutAdvisor implements BeanFactoryAware {
    @Serial
    private static final long serialVersionUID = 1L;
    /** Outside the transaction advice (lowest precedence), inside an advisor ordered before it, such as an error translation. */
    public static final int ORDER = Ordered.LOWEST_PRECEDENCE - 500;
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

    /** Creates the advisor ordered outside Spring's transaction interceptor. */
    public GuardedWriteAdmission() {
        setOrder(ORDER);
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) {
        this.beans = beanFactory;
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
            if (current.waitNanos() < 0) {
                current.semaphore().acquire();
                given = true;
            } else {
                given = current.semaphore().tryAcquire(current.waitNanos(), TimeUnit.NANOSECONDS);
            }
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
                    made = new Turns(new Semaphore(permits(properties), true), waitNanos(manager), resource(manager));
                    turns = made;
                }
            }
        }
        return made;
    }

    private @Nullable GuardedWriteProperties properties() {
        BeanFactory factory = beans;
        return factory == null ? null : factory.getBeanProvider(GuardedWriteProperties.class).getIfAvailable();
    }

    private static int permits(@Nullable GuardedWriteProperties properties) {
        return properties == null ? 1 : properties.permits();
    }

    private @Nullable PlatformTransactionManager transactionManager(@Nullable GuardedWriteProperties properties) {
        BeanFactory factory = beans;
        if (factory == null) {
            return null;
        }
        String beanName = properties == null ? null : properties.transactionManagerBeanName();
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

    /** The default timeout of the guarded transaction manager in nanoseconds, or -1 when unbounded. */
    private static long waitNanos(@Nullable PlatformTransactionManager manager) {
        if (manager instanceof AbstractPlatformTransactionManager configured && configured.getDefaultTimeout() != TransactionDefinition.TIMEOUT_DEFAULT) {
            return TimeUnit.SECONDS.toNanos(configured.getDefaultTimeout());
        }
        return -1;
    }
}
