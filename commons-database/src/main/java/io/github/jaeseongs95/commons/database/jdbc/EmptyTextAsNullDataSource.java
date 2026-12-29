// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * A DataSource whose statements write an empty text as NULL, so that every database product has one meaning for it: no value. Some products (Oracle) store {@code ''} as NULL
 * anyway, and the schema therefore keeps no column that needs it.
 *
 * <p>The place is the JDBC statement, under everything that binds a parameter: Spring's {@code JdbcClient} (named and positional parameters), {@code JdbcTemplate} and its
 * batches, and Spring Data JDBC. No single hook of Spring is under all of them. A condition that looks for "no value" must say {@code IS NULL}; {@code = ?} with an empty text
 * finds nothing.
 *
 * <p>On Oracle it also binds a text longer than {@value #ORACLE_DIRECT_BIND_CHARACTERS} characters as a temporary {@link Clob}. Oracle's thin driver sends such a text by stream
 * binding (Oracle JDBC Developer's Guide, Globalization Support: direct binding up to 32766 characters), and its stream cuts the text into pieces that can part the two halves of
 * a surrogate pair, which the database then stores as U+FFFD (seen with ojdbc17 23.26.4: a text of Hangul and emoji lost the character at position 8192). A Clob made from the
 * whole text keeps every character. The temporary Clobs of a statement are freed when it is closed, so that a pooled session does not keep them.
 */
public final class EmptyTextAsNullDataSource extends DelegatingDataSource {
    /** The setters of JDBC that take a text, each with the type under which its empty text is written as NULL. */
    private static final Map<String, Integer> NULL_TYPE_OF_TEXT_SETTER = Map.of("setString", Types.VARCHAR, "setObject", Types.VARCHAR, "setNString", Types.NVARCHAR);

    /** The longest text Oracle's thin driver binds directly; a longer one goes by stream binding. */
    static final int ORACLE_DIRECT_BIND_CHARACTERS = 32766;

    private final boolean longTextAsClob;

    public EmptyTextAsNullDataSource(DataSource target) {
        this(target, false);
    }

    /**
     * @param longTextAsClob whether a text longer than {@value #ORACLE_DIRECT_BIND_CHARACTERS} characters is bound as a temporary Clob: for Oracle, whose stream binding parts
     *     surrogate pairs
     */
    public EmptyTextAsNullDataSource(DataSource target, boolean longTextAsClob) {
        super(target);
        this.longTextAsClob = longTextAsClob;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return wrap(super.getConnection(), longTextAsClob);
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return wrap(super.getConnection(username, password), longTextAsClob);
    }

    private static Connection wrap(Connection target, boolean longTextAsClob) {
        return proxy(Connection.class, (self, method, arguments) -> {
            Object answer = forward(target, self, method, arguments);
            return switch (answer) {
                case CallableStatement statement -> statement(CallableStatement.class, statement, target, longTextAsClob);
                case PreparedStatement statement -> statement(PreparedStatement.class, statement, target, longTextAsClob);
                case null, default -> answer;
            };
        });
    }

    private static <T extends PreparedStatement> T statement(Class<T> type, T target, Connection connection, boolean longTextAsClob) {
        List<Clob> made = new ArrayList<>();
        return proxy(type, (self, method, arguments) -> {
            if (method.getDeclaringClass() == Object.class) {
                return forward(target, self, method, arguments);
            }
            if (longTextAsClob && arguments != null && arguments.length == 2 && arguments[0] instanceof Integer position && arguments[1] instanceof String text
                    && text.length() > ORACLE_DIRECT_BIND_CHARACTERS && NULL_TYPE_OF_TEXT_SETTER.containsKey(method.getName())) {
                Clob whole = method.getName().equals("setNString") ? connection.createNClob() : connection.createClob();
                made.add(whole);
                whole.setString(1, text);
                target.setClob(position, whole);
                return null;
            }
            if (method.getName().equals("close") && method.getParameterCount() == 0) {
                try {
                    return forward(target, self, method, arguments);
                } finally {
                    for (Clob clob : made) {
                        clob.free();
                    }
                    made.clear();
                }
            }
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
    private static @Nullable Object forward(Object target, Object self, Method method, @Nullable Object @Nullable [] arguments) throws Throwable {
        // Of the methods of Object a proxy hands on (hashCode, equals, toString), equals alone takes an argument.
        if (method.getDeclaringClass() == Object.class && method.getParameterCount() == 1 && arguments != null) {
            return self == arguments[0];
        }
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
