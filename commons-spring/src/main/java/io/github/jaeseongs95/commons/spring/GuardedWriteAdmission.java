// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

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
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.ResourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/**
 * Back-pressure in front of the pool for the {@link GuardedWrite} transactions. Those transactions read one application-wide guard row for update, so the database runs them one at
 * a time. A transaction that waits for the row waits on a connection it already borrowed, and the pool is small (a few connections, lent with a wait of one second). Enough of
 * them waiting together would hold every connection. Any other call of the application (a read, the answer of the call that holds the row) would then find none and be
 * answered that the pool is exhausted. So such a method first waits for its turn here, in this process, holding nothing, and only then opens its transaction: at most
 * {@link GuardedWriteProperties#permits()} of them hold a connection at once.
 *
 * <p>This is no lock of the data: the guard row stays the one place that decides the order, across processes too, and a transaction that has its turn still waits for the row
 * if another process holds it. The wait for a turn is bounded by the time a transaction has ({@code spring.transaction.default-timeout}, read from the transaction manager), and it
 * is answered as the wait for the row was when it runs out ({@link DatabaseFailure#STORE_TIMEOUT}). The two bounds add up: the transaction's own time starts only when it opens, after the
 * turn. So a call that waits its whole time for a turn and then its whole time for the row is answered after about twice that time, where a wait for the row on the connection was
 * answered after it once.
 *
 * <p>Two rules keep the waits free of cycles. A call that already has its turn (a guarded method calling another one on the same thread) does not wait again. A call that
 * arrives inside a transaction of the business database that is already open does not wait at all: that transaction may hold rows the call with the turn needs, so waiting here
 * could wait for itself. It runs as it would without this class. Every public transaction that reaches a guard read is to carry {@link GuardedWrite} and so take its turn
 * first, which leaves this as the exception for a caller that joins another's transaction. A transaction of another database holds no row of the business database (the one of the bean {@code transactionManager}), so a
 * call inside one waits for its turn like any other.
 *
 * <p>Its order puts it outside the transaction advice (so the connection is borrowed after the turn) and inside an error translation advisor of higher precedence.
 */
@Component("guardedWriteAdmission")
@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
@Slf4j
public final class GuardedWriteAdmission extends AbstractPointcutAdvisor implements BeanFactoryAware {
    @Serial
    private static final long serialVersionUID = 1L;
    /** Outside the transaction advice (lowest precedence), inside an advisor ordered before it, such as an error translation. */
    public static final int ORDER = Ordered.LOWEST_PRECEDENCE - 500;
    /** The bean name of the business transaction manager, whose default time bounds the wait. */
    private static final String TRANSACTION_MANAGER = "transactionManager";

    private final transient Pointcut pointcut = AnnotationMatchingPointcut.forMethodAnnotation(GuardedWrite.class);
    private final transient MethodInterceptor advice = this::admit;
    /** Whether the current thread has its turn: a guarded method it calls does not wait again. */
    private final transient ThreadLocal<@Nullable Boolean> admitted = new ThreadLocal<>();
    private transient volatile @Nullable Turns turns;
    private transient @Nullable BeanFactory beans;

    /**
     * The turns and how long one call waits for one, made at the first call from the settings of the context.
     *
     * @param resource what the business transaction manager binds to the thread while its transaction is open, or null when the context has no such manager (then any open
     *        transaction counts as the business one)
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
        if (inBusinessTransaction(current)) {
            LOG.debug("{} joins a transaction of the business database that is already open; it does not wait for a turn", invocation.getMethod());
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

    private static boolean inBusinessTransaction(Turns current) {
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
            throw new DatabaseException(DatabaseFailure.STORE_TIMEOUT, "The call was interrupted while it waited for its turn to write under the guard row.", interrupted);
        }
        if (!given) {
            LOG.warn("{} waited its whole transaction time for its turn to write under the guard row", invocation.getMethod().getName());
            throw new DatabaseException(DatabaseFailure.STORE_TIMEOUT, "The call waited its whole transaction time for its turn to write under the guard row.");
        }
    }

    private Turns turns() {
        Turns made = turns;
        if (made == null) {
            synchronized (this) {
                made = turns;
                if (made == null) {
                    made = new Turns(new Semaphore(permits(), true), waitNanos(), resource());
                    turns = made;
                }
            }
        }
        return made;
    }

    private int permits() {
        BeanFactory factory = beans;
        GuardedWriteProperties properties = factory == null ? null : factory.getBeanProvider(GuardedWriteProperties.class).getIfAvailable();
        return properties == null ? 1 : properties.permits();
    }

    private @Nullable Object resource() {
        BeanFactory factory = beans;
        if (factory == null || !factory.containsBean(TRANSACTION_MANAGER)) {
            return null;
        }
        return factory.getBean(TRANSACTION_MANAGER, PlatformTransactionManager.class) instanceof ResourceTransactionManager manager ? manager.getResourceFactory() : null;
    }

    /** The default time of the business transaction manager in nanoseconds, or -1 when it has none (the wait is then as unbounded as a transaction is). */
    private long waitNanos() {
        BeanFactory factory = beans;
        if (factory == null || !factory.containsBean(TRANSACTION_MANAGER)) {
            return -1;
        }
        PlatformTransactionManager manager = factory.getBean(TRANSACTION_MANAGER, PlatformTransactionManager.class);
        if (manager instanceof AbstractPlatformTransactionManager configured && configured.getDefaultTimeout() != TransactionDefinition.TIMEOUT_DEFAULT) {
            return TimeUnit.SECONDS.toNanos(configured.getDefaultTimeout());
        }
        return -1;
    }
}
