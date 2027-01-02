// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Import;

/**
 * The one way to turn {@link GuardedWrite} on: back-pressure in front of the connection pool for the transactions of the methods that carry it. Those transactions serialize on a
 * shared lock row in the database, so waiting for that row while holding a pooled connection can exhaust a small pool. A guarded method therefore acquires a process-local turn
 * before opening its transaction, so at most {@link GuardedWriteProperties#permits()} guarded transactions hold a connection at once.
 *
 * <p>The application registers one {@link GuardedWriteProperties} bean; the context does not start without it. The wait for a turn is bounded by
 * {@link GuardedWriteProperties#maxWait()}, failing with {@code DatabaseFailure.STORE_TIMEOUT}. The time limit of the transaction starts only after the turn is there.
 *
 * <p>This does not replace database locking: the shared lock row still orders writes across processes. Two rules prevent wait cycles. A re-entrant call that already holds a turn
 * on the current thread proceeds immediately. A call made inside an already active transaction of the guarded resource also proceeds immediately, because that transaction may
 * already hold locks needed by the holder of the turn. Transactions bound to another transaction manager wait normally.
 *
 * <p>The guarded transaction manager is the one {@link GuardedWriteProperties#transactionManagerBeanName()} names, else the only or primary
 * {@code PlatformTransactionManager} bean, else the bean named {@code "transactionManager"}. With several and none of these, the first guarded call fails with
 * {@code NoUniqueBeanDefinitionException}; with none at all, any active transaction counts as guarded.
 *
 * <p>Proxying: this registers Spring's infrastructure auto-proxy creator if no other is there, so the annotation works without {@code @EnableTransactionManagement} too. It does
 * not choose the proxy mode: class-based proxying is the application's choice ({@code proxyTargetClass = true}, Spring Boot's {@code spring.aop.proxy-target-class}).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Import({GuardedWriteAdmission.class, GuardedWriteProxying.class})
public @interface EnableGuardedWrites {
}
