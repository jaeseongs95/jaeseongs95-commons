// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.NClob;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLType;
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

    /**
     * Wraps {@code target} so empty strings are bound as SQL NULL.
     *
     * @param target the underlying data source
     */
    public EmptyTextAsNullDataSource(DataSource target) {
        this(target, false);
    }

    /**
     * Wraps {@code target} so empty strings are bound as SQL NULL and optionally binds long strings as temporary Clobs.
     *
     * @param target the underlying data source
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
            if (longTextAsClob && arguments != null && arguments.length >= 2 && arguments[0] instanceof Integer position
                    && bindLongOrStream(method.getName(), arguments, position, target, connection, made)) {
                return null;
            }
            if (method.getName().equals("close") && method.getParameterCount() == 0) {
                Throwable failure = null;
                Object result = null;
                try {
                    result = forward(target, self, method, arguments);
                } catch (Throwable closeFailed) {
                    failure = closeFailed;
                } finally {
                    try {
                        for (Clob clob : made) {
                            try {
                                clob.free();
                            } catch (Throwable freeFailed) {
                                if (failure == null) {
                                    failure = freeFailed;
                                } else {
                                    failure.addSuppressed(freeFailed);
                                }
                            }
                        }
                    } finally {
                        made.clear();
                    }
                }
                if (failure != null) {
                    throw failure;
                }
                return result;
            }
            // The setters that take a parameter's position first and a value second; the callable form that takes a name keeps the driver's behavior (no caller).
            if (arguments != null && arguments.length >= 2 && arguments[0] instanceof Integer position) {
                if (arguments[1] instanceof CharSequence text && text.isEmpty()) {
                    Integer nullType = NULL_TYPE_OF_TEXT_SETTER.get(method.getName());
                    if (nullType != null) {
                        Integer explicitType = "setObject".equals(method.getName()) && arguments.length >= 3 ? sqlTypeOf(arguments[2]) : null;
                        target.setNull(position, explicitType != null ? explicitType : nullType);
                        return null;
                    }
                } else if (!longTextAsClob && arguments[1] instanceof Reader reader
                        && isReaderTextSetter(method.getName())) {
                    @Nullable Object[] rewritten = interceptEmptyReader(method.getName(), arguments, position, reader, target);
                    if (rewritten == null) {
                        return null;
                    }
                    return forward(target, self, method, rewritten);
                }
            }
            return forward(target, self, method, arguments);
        });
    }

    private static boolean bindLongOrStream(String methodName, @Nullable Object[] arguments, int position, PreparedStatement target,
            Connection connection, List<Clob> made) throws SQLException {
        if (arguments[1] instanceof CharSequence text && text.length() > ORACLE_DIRECT_BIND_CHARACTERS) {
            return bindLongText(methodName, arguments, position, text.toString(), target, connection, made);
        }
        if (arguments[1] instanceof Reader reader) {
            return bindReader(methodName, arguments, position, reader, target, connection, made);
        }
        return false;
    }

    private static boolean bindLongText(String methodName, @Nullable Object[] arguments, int position, String text, PreparedStatement target,
            Connection connection, List<Clob> made) throws SQLException {
        if ("setNString".equals(methodName) && arguments.length == 2) {
            bindAsNClob(position, text, target, connection, made);
            return true;
        }
        if (("setString".equals(methodName) || "setObject".equals(methodName)) && arguments.length == 2) {
            bindAsClob(position, text, target, connection, made);
            return true;
        }
        if ("setObject".equals(methodName) && (arguments.length == 3 || arguments.length == 4)) {
            Integer sqlType = sqlTypeOf(arguments[2]);
            if (sqlType == null) {
                return false;
            }
            return switch (sqlType) {
                case Types.VARCHAR, Types.LONGVARCHAR, Types.CLOB, Types.CHAR -> {
                    bindAsClob(position, text, target, connection, made);
                    yield true;
                }
                case Types.NVARCHAR, Types.LONGNVARCHAR, Types.NCLOB, Types.NCHAR -> {
                    bindAsNClob(position, text, target, connection, made);
                    yield true;
                }
                default -> false;
            };
        }
        return false;
    }

    private static boolean isReaderTextSetter(String methodName) {
        return "setClob".equals(methodName) || "setNClob".equals(methodName)
                || "setCharacterStream".equals(methodName) || "setNCharacterStream".equals(methodName);
    }

    private static int readerNullType(String methodName) {
        return switch (methodName) {
            case "setClob" -> Types.CLOB;
            case "setNClob" -> Types.NCLOB;
            case "setNCharacterStream" -> Types.LONGNVARCHAR;
            default -> Types.LONGVARCHAR;
        };
    }

    /**
     * Peeks at most one character from a non-Oracle character stream without buffering the whole payload: binds SQL NULL when empty (matching {@code longTextAsClob=true}), or
     * returns a replacement argument array with the peeked character pushed back so the driver reads the complete stream unchanged.
     */
    private static @Nullable Object @Nullable [] interceptEmptyReader(String methodName, @Nullable Object[] arguments, int position, Reader reader,
            PreparedStatement target) throws SQLException {
        if (arguments.length == 3) {
            if (!(arguments[2] instanceof Number number)) {
                return arguments;
            }
            long limit = number.longValue();
            if (limit < 0L) {
                return arguments;
            }
            if (limit == 0L) {
                target.setNull(position, readerNullType(methodName));
                return null;
            }
        } else if (arguments.length != 2) {
            return arguments;
        }
        try {
            int first = reader.read();
            if (first < 0) {
                target.setNull(position, readerNullType(methodName));
                return null;
            }
            PushbackReader restored = new PushbackReader(reader, 1);
            restored.unread(first);
            @Nullable Object[] copy = arguments.clone();
            copy[1] = restored;
            return copy;
        } catch (IOException failure) {
            throw new SQLException("Failed to read character stream for parameter " + position, failure);
        }
    }

    private static boolean bindReader(String methodName, @Nullable Object[] arguments, int position, Reader reader, PreparedStatement target,
            Connection connection, List<Clob> made) throws SQLException {
        if (!isReaderTextSetter(methodName)) {
            return false;
        }
        boolean national = "setNClob".equals(methodName) || "setNCharacterStream".equals(methodName);
        long limit = -1L;
        if (arguments.length == 3) {
            if (!(arguments[2] instanceof Number number)) {
                return false;
            }
            limit = number.longValue();
            if (limit < 0L) {
                return false;
            }
        } else if (arguments.length != 2) {
            return false;
        }
        String text = readAll(reader, limit, position);
        if (text.isEmpty()) {
            target.setNull(position, readerNullType(methodName));
            return true;
        }
        if (national) {
            bindAsNClob(position, text, target, connection, made);
        } else {
            bindAsClob(position, text, target, connection, made);
        }
        return true;
    }

    private static String readAll(Reader reader, long limit, int position) throws SQLException {
        StringBuilder out = new StringBuilder();
        char[] buffer = new char[8192];
        long remaining = limit;
        try {
            while (limit < 0L || remaining > 0L) {
                int toRead = limit < 0L ? buffer.length : (int) Math.min(buffer.length, remaining);
                int read = reader.read(buffer, 0, toRead);
                if (read < 0) {
                    break;
                }
                out.append(buffer, 0, read);
                if (limit >= 0L) {
                    remaining -= read;
                }
            }
        } catch (IOException failure) {
            throw new SQLException("Failed to read character stream for parameter " + position, failure);
        }
        return out.toString();
    }

    private static @Nullable Integer sqlTypeOf(@Nullable Object typeArg) {
        if (typeArg instanceof Integer sqlType) {
            return sqlType;
        }
        if (typeArg instanceof SQLType sqlType) {
            return sqlType.getVendorTypeNumber();
        }
        return null;
    }

    private static void bindAsClob(int position, String text, PreparedStatement target, Connection connection, List<Clob> made) throws SQLException {
        Clob whole = connection.createClob();
        made.add(whole);
        whole.setString(1, text);
        target.setClob(position, whole);
    }

    private static void bindAsNClob(int position, String text, PreparedStatement target, Connection connection, List<Clob> made) throws SQLException {
        NClob whole = connection.createNClob();
        made.add(whole);
        whole.setString(1, text);
        target.setNClob(position, whole);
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
