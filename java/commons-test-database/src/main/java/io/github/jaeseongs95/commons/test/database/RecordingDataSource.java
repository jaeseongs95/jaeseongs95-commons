// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import javax.sql.DataSource;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/** A DataSource that records every SQL text and every parameter binding that passes through it (a test spy). */
@NullMarked
public final class RecordingDataSource extends DelegatingDataSource {
    /**
     * One bound parameter.
     *
     * @param sql the statement text
     * @param setter the JDBC setter used
     * @param type the Java type of the value, or {@code null} for a null value
     */
    public record Binding(String sql, String setter, @Nullable Class<?> type) {
    }

    /** Puts the recording data source in place of the DataSource beans of a Spring context. */
    public static final class Installer implements BeanPostProcessor {
        /** Creates the post processor. */
        public Installer() {
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            return bean instanceof DataSource dataSource && !(bean instanceof RecordingDataSource) ? new RecordingDataSource(dataSource) : bean;
        }
    }

    // Adding is constant time however many statements and rows a test writes; reading copies under the lock.
    private final List<String> statements = Collections.synchronizedList(new ArrayList<>());
    private final List<Binding> bindings = Collections.synchronizedList(new ArrayList<>());
    /** The values last bound to each statement by their index: of many rows written, only the last one is kept. */
    private final Map<String, Map<Integer, Object>> values = new ConcurrentHashMap<>();
    private volatile Consumer<String> watcher = _ -> {
    };

    /**
     * Records what goes through {@code target}.
     *
     * @param target the data source
     */
    public RecordingDataSource(DataSource target) {
        super(target);
    }

    /**
     * The SQL texts in the order they were prepared or executed.
     *
     * @return a copy
     */
    public List<String> statements() {
        synchronized (statements) {
            return List.copyOf(statements);
        }
    }

    /**
     * The bound parameters in the order they were bound.
     *
     * @return a copy
     */
    public List<Binding> bindings() {
        synchronized (bindings) {
            return List.copyOf(bindings);
        }
    }

    /**
     * The values last bound to {@code sql} that are not null, by their index, to run the same statement once more.
     *
     * @param sql the statement text
     * @return the values
     */
    public Map<Integer, Object> valuesOf(String sql) {
        return Map.copyOf(values.getOrDefault(sql, Map.of()));
    }

    /**
     * Tells {@code watcher} of every statement from now on, before it runs; a test puts a silent one back.
     *
     * @param watcher receives the SQL texts
     */
    public void watch(Consumer<String> watcher) {
        this.watcher = watcher;
    }

    /** Forgets what was recorded. */
    public void clear() {
        statements.clear();
        bindings.clear();
        values.clear();
    }

    private void record(String sql) {
        statements.add(sql);
        watcher.accept(sql);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return wrap(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return wrap(super.getConnection(username, password));
    }

    private Connection wrap(Connection connection) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
            Object result = invoke(connection, method, args);
            if ("prepareStatement".equals(method.getName()) && args != null && args[0] instanceof String sql) {
                record(sql);
                return wrapPrepared((PreparedStatement) Objects.requireNonNull(result, "prepareStatement"), sql);
            }
            if ("createStatement".equals(method.getName()) && result instanceof Statement statement) {
                return wrapStatement(statement);
            }
            return result;
        });
    }

    private Statement wrapStatement(Statement statement) {
        return (Statement) Proxy.newProxyInstance(Statement.class.getClassLoader(), new Class<?>[] {Statement.class}, (_, method, args) -> {
            if (method.getName().startsWith("execute") && args != null && args.length > 0 && args[0] instanceof String sql) {
                record(sql);
            }
            return invoke(statement, method, args);
        });
    }

    private PreparedStatement wrapPrepared(PreparedStatement statement, String sql) {
        return (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(), new Class<?>[] {PreparedStatement.class}, (_, method, args) -> {
            if (method.getName().startsWith("set") && args != null && args.length >= 2) {
                Object value = args[1];
                bindings.add(new Binding(sql, method.getName(), value == null ? null : value.getClass()));
                remember(sql, method.getName(), args[0], value);
            }
            return invoke(statement, method, args);
        });
    }

    private void remember(String sql, String setter, @Nullable Object index, @Nullable Object value) {
        if (index instanceof Integer position) {
            Map<Integer, Object> bound = values.computeIfAbsent(sql, _ -> new ConcurrentHashMap<>());
            if (value == null || "setNull".equals(setter)) {
                bound.remove(position);
            } else {
                bound.put(position, value);
            }
        }
    }

    /** Rethrown unchanged: a proxy must show the caller the exception the real call threw, not the reflection wrapper. */
    private static @Nullable Object invoke(Object target, Method method, @Nullable Object @Nullable [] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
