// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.test.Awaiting;
import org.springframework.stereotype.Component;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The turns of the guarded writes ({@link EnableGuardedWrites}) in a Spring context: a {@code @Transactional @GuardedWrite} method of a service, the transaction advice of
 * {@code @EnableTransactionManagement(proxyTargetClass = true)}, a JDBC transaction manager with a default time over an embedded H2 whose connections are counted as they are
 * borrowed. Cases:
 *
 * <ul>
 * <li>the turn first: three calls arrive while the first one is held inside its transaction: one connection is borrowed at a time, all three finish, in the order of arrival</li>
 * <li>two turns: two connections at once, never three</li>
 * <li>the time runs out: a call that waits the whole wait of the settings for its turn is answered STORE_TIMEOUT and has borrowed no connection, whatever the default time of the
 * transaction manager is</li>
 * <li>a context without the settings does not start</li>
 * <li>{@code @EnableGuardedWrites} alone, without {@code @EnableTransactionManagement}, still guards</li>
 * <li>a guarded method that calls another one on the same thread does not wait for itself (one turn, no deadlock)</li>
 * <li>a guarded call made inside a transaction that is already open runs at once, while another call holds the turn</li>
 * <li>a guarded write that fails gives its turn back: the next call gets it at once</li>
 * <li>a call interrupted while it waits for its turn is answered STORE_TIMEOUT, keeps its interrupt, borrowed nothing and leaves the turn to the next call</li>
 * <li>a number of turns of 0 or -1 stops the context: no turn would ever be given, so every guarded write would wait out its time</li>
 * <li>a guarded call made inside an open transaction of another transaction manager waits for its turn: only a transaction of the guarded resource may hold rows the call with
 *     the turn needs</li>
 * </ul>
 */
@VeridgerKind("UNIT")
class GuardedWriteAdmissionTest {
    private static final long WAIT_SECONDS = 20;

    private AnnotationConfigApplicationContext context;
    private Writes writes;
    private Nested nested;
    private CountingDataSource connections;
    private DataSourceTransactionManager transactionManager;
    private DataSourceTransactionManager settingsTransactionManager;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    @BeforeEach
    void openContextAndCheckAdvised() {
        context = new AnnotationConfigApplicationContext();
        TestPropertyValues.of("test.guarded-writes.permits=1").applyTo(context);
        context.register(Context.class);
        context.refresh();
        writes = context.getBean(Writes.class);
        nested = context.getBean(Nested.class);
        connections = context.getBean(CountingDataSource.class);
        transactionManager = context.getBean("transactionManager", DataSourceTransactionManager.class);
        settingsTransactionManager = context.getBean("settingsTransactionManager", DataSourceTransactionManager.class);
        assertTrue(AopUtils.isAopProxy(writes));
    }

    @AfterEach
    void close() {
        threads.shutdownNow();
        if (context != null) {
            context.close();
        }
    }

    /** The connections of the embedded database, counted as they are borrowed and given back. */
    @NullMarked
    static final class CountingDataSource extends DelegatingDataSource {
        final AtomicInteger open = new AtomicInteger();
        final AtomicInteger most = new AtomicInteger();
        final AtomicInteger borrowed = new AtomicInteger();

        CountingDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            borrowed.incrementAndGet();
            most.accumulateAndGet(open.incrementAndGet(), Math::max);
            return (Connection) java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, arguments) -> {
                if ("close".equals(method.getName())) {
                    open.decrementAndGet();
                }
                try {
                    return method.invoke(connection, arguments);
                } catch (java.lang.reflect.InvocationTargetException failure) {
                    throw failure.getCause();
                }
            });
        }
    }

    /** A guarded write that waits inside its transaction until it is let go, and records the order in which the calls got their turn. Read through its methods: it is a proxy. */
    @Service
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    static class Writes {
        private final List<String> order = java.util.Collections.synchronizedList(new ArrayList<>());
        private final Map<String, CountDownLatch> inside = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<String, CountDownLatch> release = new java.util.concurrent.ConcurrentHashMap<>();
        private final Nested nested;

        @Transactional
        @GuardedWrite
        public String write(String name) throws InterruptedException {
            order.add(name);
            inside.computeIfAbsent(name, _ -> new CountDownLatch(1)).countDown();
            assertTrue(release.computeIfAbsent(name, _ -> new CountDownLatch(1)).await(WAIT_SECONDS, TimeUnit.SECONDS), name + " was let go");
            return name;
        }

        @Transactional
        @GuardedWrite
        public String fail(String name) {
            order.add(name);
            throw new IllegalArgumentException("refused: " + name);
        }

        /** Without a transaction of its own: the call it makes joins its turn and not its transaction. */
        @GuardedWrite
        public String outer(String name) {
            return nested.inner(name);
        }

        public List<String> order() {
            return List.copyOf(order);
        }

        public void open(String name) {
            release.computeIfAbsent(name, _ -> new CountDownLatch(1)).countDown();
        }

        public void awaitInside(String name) throws InterruptedException {
            assertTrue(inside.computeIfAbsent(name, _ -> new CountDownLatch(1)).await(WAIT_SECONDS, TimeUnit.SECONDS), name + " got its turn");
        }
    }

    /** A guarded write another one calls, or a caller inside its own transaction. */
    @Service
    static class Nested {
        @Transactional
        @GuardedWrite
        public String inner(String name) {
            return name;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import({Settings.class, Writes.class, Nested.class})
    static class Context {
        @Bean
        EmbeddedDatabase businessDatabase() {
            return emptyDatabase();
        }

        @Bean("contextCountingDataSource")
        CountingDataSource dataSource(@Qualifier("businessDatabase") EmbeddedDatabase businessDatabase) {
            return new CountingDataSource(businessDatabase);
        }

        @Bean
        @Primary
        DataSourceTransactionManager transactionManager(@Qualifier("contextCountingDataSource") CountingDataSource dataSource) {
            DataSourceTransactionManager manager = new DataSourceTransactionManager(dataSource);
            // Far beyond what the tests wait: a wait that took it for its own would not end in time.
            manager.setDefaultTimeout(600);
            return manager;
        }

        /** A second database with its own transaction manager. */
        @Bean
        EmbeddedDatabase settingsDataSource() {
            return emptyDatabase();
        }

        @Bean
        DataSourceTransactionManager settingsTransactionManager(@Qualifier("settingsDataSource") EmbeddedDatabase settingsDataSource) {
            return new DataSourceTransactionManager(settingsDataSource);
        }
    }

    private static EmbeddedDatabase emptyDatabase() {
        return new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    }

    private static void assertTimedOut(Throwable answer) {
        assertEquals(DatabaseFailure.STORE_TIMEOUT, assertInstanceOf(DatabaseException.class, answer).code());
    }

    @Test
    void oneConnectionAtATimeInTheOrderOfArrival() throws Exception {
        List<Future<String>> calls = new ArrayList<>();
        calls.add(threads.submit(() -> writes.write("first")));
        writes.awaitInside("first");
        for (String name : List.of("second", "third")) {
            calls.add(submitQueued(() -> writes.write(name)));
        }
        assertEquals(1, connections.open.get(), "only the call with the turn holds a connection while the others wait");
        for (String name : List.of("first", "second", "third")) {
            writes.open(name);
        }
        for (Future<String> call : calls) {
            call.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }
        assertEquals(List.of("first", "second", "third"), writes.order());
        assertEquals(1, connections.most.get(), "never more than one connection at once");
        assertEquals(3, connections.borrowed.get());
    }

    @Test
    void twoTurnsLetTwoConnectionsAndNeverThree() {
        new ApplicationContextRunner().withUserConfiguration(Context.class).withPropertyValues("test.guarded-writes.permits=2").run(ofTwo -> {
            Writes two = ofTwo.getBean(Writes.class);
            CountingDataSource counted = ofTwo.getBean(CountingDataSource.class);
            List<Future<String>> calls = new ArrayList<>();
            calls.add(threads.submit(() -> two.write("first")));
            calls.add(threads.submit(() -> two.write("second")));
            two.awaitInside("first");
            two.awaitInside("second");
            calls.add(submitQueued(() -> two.write("third")));
            assertEquals(2, counted.open.get());
            for (String name : List.of("first", "second", "third")) {
                two.open(name);
            }
            for (Future<String> call : calls) {
                call.get(WAIT_SECONDS, TimeUnit.SECONDS);
            }
            assertEquals(2, counted.most.get());
        });
    }

    @Test
    void aCallThatWaitsTheWholeWaitIsAStoreTimeoutAndBorrowedNothing() {
        new ApplicationContextRunner().withUserConfiguration(Context.class).withPropertyValues("test.guarded-writes.max-wait=PT2S").run(ofShortWait -> {
            Writes service = ofShortWait.getBean(Writes.class);
            CountingDataSource counted = ofShortWait.getBean(CountingDataSource.class);
            Future<String> first = threads.submit(() -> service.write("first"));
            service.awaitInside("first");
            long started = System.nanoTime();
            Future<String> second = threads.submit(() -> service.write("second"));
            ExecutionException failure = assertThrows(ExecutionException.class, () -> second.get(WAIT_SECONDS, TimeUnit.SECONDS));
            long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            assertTimedOut(failure.getCause());
            assertTrue(waited >= 1_900, "the wait is the one of the settings (2 s): " + waited + " ms");
            assertEquals(1, counted.borrowed.get(), "the call that ran out of time never borrowed a connection");
            assertFalse(service.order().contains("second"));
            service.open("first");
            assertEquals("first", first.get(WAIT_SECONDS, TimeUnit.SECONDS));
        });
    }

    @Test
    void aGuardedCallInsideAGuardedCallDoesNotWaitForItself() throws Exception {
        assertEquals("nested", threads.submit(() -> writes.outer("nested")).get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals("next", threads.submit(() -> writes.outer("next")).get(WAIT_SECONDS, TimeUnit.SECONDS), "the one turn was given back once");
    }

    @Test
    void aGuardedCallInsideATransactionThatIsAlreadyOpenRunsAtOnce() throws Exception {
        Future<String> holder = threads.submit(() -> writes.write("holder"));
        writes.awaitInside("holder");
        TransactionTemplate transactions = new TransactionTemplate(transactionManager);
        String joined = threads.submit(() -> transactions.execute(_ -> nested.inner("joined"))).get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertEquals("joined", joined);
        writes.open("holder");
        holder.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    @Test
    void aGuardedCallInsideATransactionOfAnotherDatabaseWaitsForItsTurn() throws Exception {
        Future<String> holder = threads.submit(() -> writes.write("holder"));
        writes.awaitInside("holder");
        TransactionTemplate settings = new TransactionTemplate(settingsTransactionManager);
        Future<String> other = submitQueued(() -> settings.execute(_ -> nested.inner("other")));
        assertFalse(other.isDone(), "the call inside the settings transaction waits for the turn the holder has");
        writes.open("holder");
        holder.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertEquals("other", other.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals(2, connections.borrowed.get(), "the call opened a business transaction of its own once it had the turn");
    }

    @Test
    void aGuardedWriteThatFailsGivesItsTurnBack() throws Exception {
        ExecutionException failed = assertThrows(ExecutionException.class,
                () -> threads.submit(() -> writes.fail("failing")).get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertInstanceOf(IllegalArgumentException.class, failed.getCause());
        Future<String> next = threads.submit(() -> writes.write("next"));
        writes.awaitInside("next");
        writes.open("next");
        assertEquals("next", next.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals(List.of("failing", "next"), writes.order());
    }

    @Test
    void aCallInterruptedWhileItWaitsIsAStoreTimeoutAndTakesNoTurn() throws Exception {
        Future<String> holder = threads.submit(() -> writes.write("holder"));
        writes.awaitInside("holder");
        java.util.concurrent.atomic.AtomicBoolean stillInterrupted = new java.util.concurrent.atomic.AtomicBoolean();
        AtomicReference<Throwable> answer = new AtomicReference<>();
        Thread waiting = Thread.ofVirtual().start(() -> {
            try {
                writes.write("interrupted");
            } catch (Throwable failure) {
                answer.set(failure);
                stillInterrupted.set(Thread.currentThread().isInterrupted());
            }
        });
        waitUntilParkedForTurn(waiting);
        waiting.interrupt();
        waiting.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
        assertTimedOut(answer.get());
        assertTrue(stillInterrupted.get(), "the interrupt is kept for the caller");
        writes.open("holder");
        holder.get(WAIT_SECONDS, TimeUnit.SECONDS);
        Future<String> next = threads.submit(() -> writes.write("next"));
        writes.awaitInside("next");
        writes.open("next");
        assertEquals("next", next.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals(List.of("holder", "next"), writes.order(), "the interrupted call never got a turn and left none taken");
        assertEquals(2, connections.borrowed.get());
    }

    /** The number of turns and the wait as an application gives them: from settings of its own. The wait outlasts every wait of these tests. */
    @Configuration(proxyBeanMethods = false)
    static class Settings {
        @Bean
        GuardedWriteProperties guardedWriteProperties(@Value("${test.guarded-writes.permits:1}") int permits, @Value("${test.guarded-writes.max-wait:PT60S}") String maxWait) {
            return new GuardedWriteProperties(permits, Duration.parse(maxWait));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1"})
    void fewerThanOneTurnStopsTheContext(String permits) {
        new ApplicationContextRunner().withUserConfiguration(Settings.class).withPropertyValues("test.guarded-writes.permits=" + permits).run(context -> {
            Throwable failure = context.getStartupFailure();
            assertNotNull(failure, "the context started");
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(failure);
            assertInstanceOf(IllegalArgumentException.class, cause);
            assertTrue(cause.getMessage().contains("permits"), cause.toString());
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import({Settings.class, Writes.class, Nested.class})
    static class SingleCustomNamedManagerContext {
        @Bean
        EmbeddedDatabase database() {
            return emptyDatabase();
        }

        @Bean("customCountingDataSource")
        CountingDataSource dataSource(EmbeddedDatabase database) {
            return new CountingDataSource(database);
        }

        @Bean
        DataSourceTransactionManager customTxManager(@Qualifier("customCountingDataSource") CountingDataSource dataSource) {
            DataSourceTransactionManager manager = new DataSourceTransactionManager(dataSource);
            manager.setDefaultTimeout(2);
            return manager;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import(Nested.class)
    static class NamedManagerContext {
        @Bean
        GuardedWriteProperties guardedWriteProperties() {
            return new GuardedWriteProperties(1, Duration.ofSeconds(60), "primaryCustomTx");
        }

        @Bean
        EmbeddedDatabase firstDatabase() {
            return emptyDatabase();
        }

        @Bean
        EmbeddedDatabase secondDatabase() {
            return emptyDatabase();
        }

        @Bean
        DataSourceTransactionManager primaryCustomTx(@Qualifier("firstDatabase") EmbeddedDatabase firstDatabase) {
            DataSourceTransactionManager manager = new DataSourceTransactionManager(firstDatabase);
            manager.setDefaultTimeout(2);
            return manager;
        }

        @Bean
        DataSourceTransactionManager otherCustomTx(@Qualifier("secondDatabase") EmbeddedDatabase secondDatabase) {
            DataSourceTransactionManager manager = new DataSourceTransactionManager(secondDatabase);
            manager.setDefaultTimeout(2);
            return manager;
        }

        @Bean
        NamedWrites namedWrites() {
            return new NamedWrites();
        }
    }

    static class NamedWrites {
        private final CountDownLatch inside = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @GuardedWrite
        public String hold(DataSourceTransactionManager primary) {
            return new TransactionTemplate(primary).execute(_ -> {
                inside.countDown();
                try {
                    assertTrue(release.await(WAIT_SECONDS, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return "held";
            });
        }

        @GuardedWrite
        public String joinPrimary() {
            return "joined";
        }

        @GuardedWrite
        public String afterWait() {
            return "after-wait";
        }

        boolean awaitInside() throws InterruptedException {
            return inside.await(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        void release() {
            release.countDown();
        }
    }

    @Test
    void normalizesBlankTransactionManagerBeanNameAndOmitsComponentStereotype() {
        Duration wait = Duration.ofSeconds(1);
        assertNull(new GuardedWriteProperties(1, wait).transactionManagerBeanName());
        assertNull(new GuardedWriteProperties(1, wait, "   ").transactionManagerBeanName());
        assertEquals("customTx", new GuardedWriteProperties(2, wait, " customTx ").transactionManagerBeanName());
        assertNull(GuardedWriteAdmission.class.getAnnotation(Component.class));
        assertNull(UtcTimestampColumns.class.getAnnotation(Component.class));
    }

    // TODO-CASE a wait for a turn that is zero or negative is refused
    @ParameterizedTest
    @ValueSource(strings = {"PT0S", "PT-1S"})
    void aWaitThatIsNotPositiveIsRefused(String wait) {
        Duration maxWait = Duration.parse(wait);
        assertThrows(IllegalArgumentException.class, () -> new GuardedWriteProperties(1, maxWait));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableGuardedWrites
    @Import(GuardedOnly.class)
    static class NoSettingsContext {
    }

    // TODO-CASE a context that enables guarded writes without their settings does not start
    @Test
    void aContextWithoutTheSettingsDoesNotStart() {
        new ApplicationContextRunner().withUserConfiguration(NoSettingsContext.class).run(context -> {
            Throwable failure = context.getStartupFailure();
            assertNotNull(failure, "the context started");
            assertInstanceOf(NoSuchBeanDefinitionException.class, NestedExceptionUtils.getMostSpecificCause(failure));
        });
    }

    /** No {@code @EnableTransactionManagement} and no AspectJ: only what the annotation brings applies the advisor. */
    @Configuration(proxyBeanMethods = false)
    @EnableGuardedWrites
    @Import({Settings.class, InterfaceWrites.class})
    static class WithoutTransactionManagementContext {
    }

    interface Held {
        String hold() throws InterruptedException;

        void awaitInside() throws InterruptedException;

        void release();
    }

    static class InterfaceWrites implements Held {
        private final CountDownLatch inside = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        @GuardedWrite
        public String hold() throws InterruptedException {
            inside.countDown();
            assertTrue(release.await(WAIT_SECONDS, TimeUnit.SECONDS));
            return "held";
        }

        @Override
        public void awaitInside() throws InterruptedException {
            assertTrue(inside.await(WAIT_SECONDS, TimeUnit.SECONDS));
        }

        @Override
        public void release() {
            release.countDown();
        }
    }

    // TODO-CASE enabling guarded writes guards a method without transaction management or AspectJ and forces no class proxy
    @Test
    void theAnnotationAloneAppliesTheTurnsThroughAnInterfaceProxy() {
        new ApplicationContextRunner().withUserConfiguration(WithoutTransactionManagementContext.class).run(context -> {
            Held service = context.getBean(Held.class);
            assertTrue(AopUtils.isJdkDynamicProxy(service), "the proxy mode is not forced");
            Future<String> holder = threads.submit(service::hold);
            service.awaitInside();
            Future<String> queued = submitQueued(service::hold);
            assertFalse(queued.isDone());
            service.release();
            assertEquals("held", holder.get(WAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals("held", queued.get(WAIT_SECONDS, TimeUnit.SECONDS));
        });
    }

    @Test
    void resolvesUniqueCustomNamedTransactionManagerWithoutHardcodedName() {
        new ApplicationContextRunner().withUserConfiguration(SingleCustomNamedManagerContext.class).run(ctx -> {
            Writes service = ctx.getBean(Writes.class);
            DataSourceTransactionManager tx = ctx.getBean("customTxManager", DataSourceTransactionManager.class);
            Future<String> holder = threads.submit(() -> service.write("holder"));
            service.awaitInside("holder");
            TransactionTemplate template = new TransactionTemplate(tx);
            String joined = threads.submit(() -> template.execute(_ -> ctx.getBean(Nested.class).inner("joined"))).get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertEquals("joined", joined);
            service.open("holder");
            assertEquals("holder", holder.get(WAIT_SECONDS, TimeUnit.SECONDS));
        });
    }

    @Service
    static class GuardedOnly {
        @GuardedWrite
        public String call() {
            return "ran";
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import({Settings.class, GuardedOnly.class})
    static class AmbiguousManagersContext {
        @Bean
        EmbeddedDatabase firstDatabase() {
            return emptyDatabase();
        }

        @Bean
        EmbeddedDatabase secondDatabase() {
            return emptyDatabase();
        }

        @Bean
        DataSourceTransactionManager firstTx(@Qualifier("firstDatabase") EmbeddedDatabase firstDatabase) {
            return new DataSourceTransactionManager(firstDatabase);
        }

        @Bean
        DataSourceTransactionManager secondTx(@Qualifier("secondDatabase") EmbeddedDatabase secondDatabase) {
            return new DataSourceTransactionManager(secondDatabase);
        }
    }

    @Test
    void failsFastWhenMultipleTransactionManagersAreAmbiguous() {
        new ApplicationContextRunner().withUserConfiguration(AmbiguousManagersContext.class).run(ctx -> {
            GuardedOnly service = ctx.getBean(GuardedOnly.class);
            var failure = assertThrows(org.springframework.beans.factory.NoUniqueBeanDefinitionException.class, service::call);
            assertTrue(failure.getMessage().contains("GuardedWriteProperties.transactionManagerBeanName()"), failure.getMessage());
        });
    }

    @Test
    void resolvesExplicitTransactionManagerBeanNameWhenMultipleManagersExist() {
        new ApplicationContextRunner().withUserConfiguration(NamedManagerContext.class).run(ctx -> {
            NamedWrites service = ctx.getBean(NamedWrites.class);
            DataSourceTransactionManager primary = ctx.getBean("primaryCustomTx", DataSourceTransactionManager.class);
            DataSourceTransactionManager other = ctx.getBean("otherCustomTx", DataSourceTransactionManager.class);

            Future<String> holder = threads.submit(() -> service.hold(primary));
            assertTrue(service.awaitInside());

            // Inside the configured guarded transaction manager: proceeds immediately.
            String joined = threads.submit(() -> new TransactionTemplate(primary).execute(_ -> service.joinPrimary()))
                    .get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertEquals("joined", joined);

            // Inside another transaction manager: waits for the turn until holder finishes.
            Future<String> blocked = submitQueued(() -> new TransactionTemplate(other).execute(_ -> service.afterWait()));
            assertFalse(blocked.isDone());
            service.release();
            assertEquals("held", holder.get(WAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals("after-wait", blocked.get(WAIT_SECONDS, TimeUnit.SECONDS));
        });
    }

    @Configuration(proxyBeanMethods = false)
    @org.springframework.boot.context.properties.EnableConfigurationProperties(BoundPropsTarget.class)
    static class BindingConfig {
    }

    @org.springframework.boot.context.properties.ConfigurationProperties(prefix = "app.guarded")
    record BoundPropsTarget(GuardedWriteProperties write) {
    }

    @Test
    void bindsGuardedWritePropertiesViaSpringBoot4BinderAndConfigurationProperties() {
        var sourceOnlyPermits = new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
                Map.of("app.guarded.permits", "3", "app.guarded.max-wait", "30s"));
        GuardedWriteProperties permitsOnly = new org.springframework.boot.context.properties.bind.Binder(sourceOnlyPermits)
                .bindOrCreate("app.guarded", GuardedWriteProperties.class);
        assertEquals(3, permitsOnly.permits());
        assertEquals(Duration.ofSeconds(30), permitsOnly.maxWait());
        assertNull(permitsOnly.transactionManagerBeanName());

        var sourceBoth = new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
                Map.of("app.guarded.permits", "4", "app.guarded.max-wait", "2m", "app.guarded.transaction-manager-bean-name", " customTx "));
        GuardedWriteProperties both = new org.springframework.boot.context.properties.bind.Binder(sourceBoth)
                .bindOrCreate("app.guarded", GuardedWriteProperties.class);
        assertEquals(4, both.permits());
        assertEquals(Duration.ofMinutes(2), both.maxWait());
        assertEquals("customTx", both.transactionManagerBeanName());

        var invalidSource = new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
                Map.of("app.guarded.permits", "0", "app.guarded.max-wait", "30s"));
        assertThrows(org.springframework.boot.context.properties.bind.BindException.class,
                () -> new org.springframework.boot.context.properties.bind.Binder(invalidSource)
                        .bindOrCreate("app.guarded", GuardedWriteProperties.class));

        var withoutWait = new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
                Map.of("app.guarded.permits", "3"));
        assertThrows(org.springframework.boot.context.properties.bind.BindException.class,
                () -> new org.springframework.boot.context.properties.bind.Binder(withoutWait)
                        .bindOrCreate("app.guarded", GuardedWriteProperties.class));

        new ApplicationContextRunner()
                .withUserConfiguration(BindingConfig.class)
                .withPropertyValues("app.guarded.write.permits=2", "app.guarded.write.max-wait=5s", "app.guarded.write.transaction-manager-bean-name=primaryCustomTx")
                .run(ctx -> {
                    BoundPropsTarget target = ctx.getBean(BoundPropsTarget.class);
                    assertEquals(2, target.write().permits());
                    assertEquals("primaryCustomTx", target.write().transactionManagerBeanName());
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class NonTxNamedBeanConfig {
        @Bean("transactionManager")
        String notATransactionManager() {
            return "not-a-tx-manager";
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import({Settings.class, GuardedOnly.class, NonTxNamedBeanConfig.class})
    static class NonTxNamedWithZeroManagersConfig {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import({Settings.class, GuardedOnly.class, NonTxNamedBeanConfig.class})
    static class NonTxNamedWithTwoManagersConfig {
        @Bean
        EmbeddedDatabase firstDatabase() {
            return emptyDatabase();
        }

        @Bean
        EmbeddedDatabase secondDatabase() {
            return emptyDatabase();
        }

        @Bean
        DataSourceTransactionManager firstTx(@Qualifier("firstDatabase") EmbeddedDatabase firstDatabase) {
            return new DataSourceTransactionManager(firstDatabase);
        }

        @Bean
        DataSourceTransactionManager secondTx(@Qualifier("secondDatabase") EmbeddedDatabase secondDatabase) {
            return new DataSourceTransactionManager(secondDatabase);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import({Settings.class, GuardedOnly.class})
    static class PrimaryAmongCustomNamedManagersConfig {
        @Bean
        EmbeddedDatabase firstDatabase() {
            return emptyDatabase();
        }

        @Bean
        EmbeddedDatabase secondDatabase() {
            return emptyDatabase();
        }

        @Bean
        @Primary
        DataSourceTransactionManager customPrimary(@Qualifier("firstDatabase") EmbeddedDatabase firstDatabase) {
            DataSourceTransactionManager tx = new DataSourceTransactionManager(firstDatabase);
            tx.setDefaultTimeout(2);
            return tx;
        }

        @Bean
        DataSourceTransactionManager customSecondary(@Qualifier("secondDatabase") EmbeddedDatabase secondDatabase) {
            return new DataSourceTransactionManager(secondDatabase);
        }

        @Bean
        PrimaryNamedWrites primaryNamedWrites() {
            return new PrimaryNamedWrites();
        }
    }

    static class PrimaryNamedWrites {
        private final CountDownLatch inside = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @GuardedWrite
        public String hold(DataSourceTransactionManager primary) {
            return new TransactionTemplate(primary).execute(_ -> {
                inside.countDown();
                try {
                    assertTrue(release.await(WAIT_SECONDS, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return "held";
            });
        }

        @GuardedWrite
        public String joinPrimary() {
            return "joined";
        }

        @GuardedWrite
        public String afterWait() {
            return "after-wait";
        }

        boolean awaitInside() throws InterruptedException {
            return inside.await(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        void release() {
            release.countDown();
        }
    }

    @Test
    void detectsAmbiguousManagersInParentContextAndChecksDefaultBeanType() {
        try (var parent = new org.springframework.context.annotation.AnnotationConfigApplicationContext(ParentTwoManagersConfig.class);
             var child = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            child.setParent(parent);
            child.register(ChildGuardedConfig.class);
            child.refresh();
            GuardedOnly service = child.getBean(GuardedOnly.class);
            assertThrows(org.springframework.beans.factory.NoUniqueBeanDefinitionException.class, service::call);
        }

        new ApplicationContextRunner().withUserConfiguration(NonTxNamedWithZeroManagersConfig.class).run(ctx ->
                assertEquals("ran", ctx.getBean(GuardedOnly.class).call()));

        new ApplicationContextRunner().withUserConfiguration(NonTxNamedWithTwoManagersConfig.class).run(ctx ->
                assertThrows(org.springframework.beans.factory.NoUniqueBeanDefinitionException.class, () -> ctx.getBean(GuardedOnly.class).call()));

        new ApplicationContextRunner().withUserConfiguration(PrimaryAmongCustomNamedManagersConfig.class).run(ctx -> {
            PrimaryNamedWrites service = ctx.getBean(PrimaryNamedWrites.class);
            DataSourceTransactionManager primary = ctx.getBean("customPrimary", DataSourceTransactionManager.class);
            DataSourceTransactionManager secondary = ctx.getBean("customSecondary", DataSourceTransactionManager.class);

            Future<String> holder = threads.submit(() -> service.hold(primary));
            assertTrue(service.awaitInside());

            String joined = threads.submit(() -> new TransactionTemplate(primary).execute(_ -> service.joinPrimary()))
                    .get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertEquals("joined", joined);

            Future<String> blocked = submitQueued(() -> new TransactionTemplate(secondary).execute(_ -> service.afterWait()));
            assertFalse(blocked.isDone());
            service.release();
            assertEquals("held", holder.get(WAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals("after-wait", blocked.get(WAIT_SECONDS, TimeUnit.SECONDS));
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import({Settings.class})
    static class DefaultNamedFallbackAmongTwoManagersConfig {
        @Bean
        EmbeddedDatabase firstDatabase() {
            return emptyDatabase();
        }

        @Bean
        EmbeddedDatabase secondDatabase() {
            return emptyDatabase();
        }

        @Bean
        DataSourceTransactionManager transactionManager(@Qualifier("firstDatabase") EmbeddedDatabase firstDatabase) {
            DataSourceTransactionManager tx = new DataSourceTransactionManager(firstDatabase);
            tx.setDefaultTimeout(2);
            return tx;
        }

        @Bean
        DataSourceTransactionManager auditTransactionManager(@Qualifier("secondDatabase") EmbeddedDatabase secondDatabase) {
            DataSourceTransactionManager tx = new DataSourceTransactionManager(secondDatabase);
            tx.setDefaultTimeout(2);
            return tx;
        }

        @Bean
        DefaultNamedWrites defaultNamedWrites() {
            return new DefaultNamedWrites();
        }
    }

    static class DefaultNamedWrites {
        private final CountDownLatch inside = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Transactional("transactionManager")
        @GuardedWrite
        public String hold() throws InterruptedException {
            inside.countDown();
            assertTrue(release.await(WAIT_SECONDS, TimeUnit.SECONDS));
            return "held";
        }

        @Transactional("transactionManager")
        @GuardedWrite
        public String joinDefault() {
            return "joined";
        }

        @Transactional("transactionManager")
        @GuardedWrite
        public String afterWait() {
            return "after-wait";
        }

        boolean awaitInside() throws InterruptedException {
            return inside.await(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        void release() {
            release.countDown();
        }
    }

    @Test
    void fallsBackToDefaultTransactionManagerBeanNameWithoutPrimary() {
        new ApplicationContextRunner().withUserConfiguration(DefaultNamedFallbackAmongTwoManagersConfig.class).run(ctx -> {
            DefaultNamedWrites service = ctx.getBean(DefaultNamedWrites.class);
            DataSourceTransactionManager defaultTx = ctx.getBean("transactionManager", DataSourceTransactionManager.class);
            DataSourceTransactionManager auditTx = ctx.getBean("auditTransactionManager", DataSourceTransactionManager.class);

            Future<String> holder = threads.submit(service::hold);
            assertTrue(service.awaitInside());

            // Inside the fallback "transactionManager": proceeds immediately without waiting on itself.
            String joined = threads.submit(() -> new TransactionTemplate(defaultTx).execute(_ -> service.joinDefault()))
                    .get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertEquals("joined", joined);

            // Inside a different transaction manager: waits until holder releases.
            Future<String> blocked = submitQueued(() -> new TransactionTemplate(auditTx).execute(_ -> service.afterWait()));
            assertFalse(blocked.isDone());
            service.release();
            assertEquals("held", holder.get(WAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals("after-wait", blocked.get(WAIT_SECONDS, TimeUnit.SECONDS));
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class ParentTwoManagersConfig {
        @Bean
        EmbeddedDatabase parentDbOne() {
            return emptyDatabase();
        }

        @Bean
        EmbeddedDatabase parentDbTwo() {
            return emptyDatabase();
        }

        @Bean
        DataSourceTransactionManager parentTxOne(@Qualifier("parentDbOne") EmbeddedDatabase db) {
            return new DataSourceTransactionManager(db);
        }

        @Bean
        DataSourceTransactionManager parentTxTwo(@Qualifier("parentDbTwo") EmbeddedDatabase db) {
            return new DataSourceTransactionManager(db);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @EnableGuardedWrites
    @Import({Settings.class, GuardedOnly.class})
    static class ChildGuardedConfig {
    }

    /** Makes the call on a thread of its own and returns once that thread waits for its turn. */
    private <T> Future<T> submitQueued(Callable<T> call) throws InterruptedException {
        AtomicReference<Thread> caller = new AtomicReference<>();
        Future<T> answer = threads.submit(() -> {
            caller.set(Thread.currentThread());
            return call.call();
        });
        Awaiting.until(() -> caller.get() != null, Duration.ofSeconds(WAIT_SECONDS), "the call began");
        waitUntilParkedForTurn(caller.get());
        return answer;
    }

    /** On its way into a guarded write a call waits with a time limit for one thing only: its turn. */
    private static void waitUntilParkedForTurn(Thread caller) throws InterruptedException {
        Awaiting.until(() -> caller.getState() == Thread.State.TIMED_WAITING, Duration.ofSeconds(WAIT_SECONDS), "the call waits for its turn");
    }
}
