// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;

import javax.sql.DataSource;

import org.jspecify.annotations.NonNull;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * A DataSource whose statements write an empty text as NULL, so that every database product has one meaning for it: no value. Some products (Oracle) store {@code ''} as NULL
 * anyway, and the schema therefore keeps no column that needs it.
 *
 * <p>The place is the JDBC statement, under everything that binds a parameter: Spring's {@code JdbcClient} (named and positional parameters), {@code JdbcTemplate} and its
 * batches, and Spring Data JDBC. No single hook of Spring is under all of them. A condition that looks for "no value" must say {@code IS NULL}; {@code = ?} with an empty text
 * finds nothing.
 */
public final class EmptyTextAsNullDataSource extends DelegatingDataSource {
    /** The setters of JDBC that take a text, each with the type under which its empty text is written as NULL. */
    private static final Map<String, Integer> NULL_TYPE_OF_TEXT_SETTER = Map.of("setString", Types.VARCHAR, "setObject", Types.VARCHAR, "setNString", Types.NVARCHAR);

    public EmptyTextAsNullDataSource(DataSource target) {
        super(target);
    }

    @Override
    public @NonNull Connection getConnection() throws SQLException {
        return wrap(super.getConnection());
    }

    @Override
    public @NonNull Connection getConnection(@NonNull String username, @NonNull String password) throws SQLException {
        return wrap(super.getConnection(username, password));
    }

    private static Connection wrap(Connection target) {
        return proxy(Connection.class, (self, method, arguments) -> {
            Object answer = forward(target, self, method, arguments);
            return switch (answer) {
                case CallableStatement statement -> statement(CallableStatement.class, statement);
                case PreparedStatement statement -> statement(PreparedStatement.class, statement);
                case null, default -> answer;
            };
        });
    }

    private static <T extends PreparedStatement> T statement(Class<T> type, T target) {
        return proxy(type, (self, method, arguments) -> {
            // The setters that take a parameter's position first and a value second; the callable form that takes a name keeps the driver's behavior (no caller).
            if (arguments != null && arguments.length >= 2 && arguments[0] instanceof Integer position
                    && arguments[1] instanceof CharSequence text && text.isEmpty()) {
                Integer nullType = NULL_TYPE_OF_TEXT_SETTER.get(method.getName());
                if (nullType != null) {
                    target.setNull(position, nullType);
                    return null;
                }
            }
            return forward(target, self, method, arguments);
        });
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(EmptyTextAsNullDataSource.class.getClassLoader(), new Class<?>[] {type}, handler));
    }

    /** The call on the driver's object, with the driver's own exception; equality is the proxy's own identity. */
    private static Object forward(Object target, Object self, Method method, Object[] arguments) throws Throwable {
        // Of the methods of Object a proxy hands on (hashCode, equals, toString), equals alone takes an argument.
        if (method.getDeclaringClass() == Object.class && method.getParameterCount() == 1) {
            return self == arguments[0];
        }
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
