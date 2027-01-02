// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.io.FilterReader;
import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.io.Writer;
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
import java.sql.Statement;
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
 *
 * <p>A character stream with a declared length that ends before it is an {@link SQLException} and not a shorter stored text. {@code getConnection()} of a statement is the
 * wrapped connection, so a statement made through it writes an empty text the same way.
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
            Connection wrapped = (Connection) self;
            return switch (answer) {
                case CallableStatement statement -> statement(CallableStatement.class, statement, target, wrapped, longTextAsClob);
                case PreparedStatement statement -> statement(PreparedStatement.class, statement, target, wrapped, longTextAsClob);
                case Statement statement -> plainStatement(statement, wrapped);
                case null, default -> answer;
            };
        });
    }

    private sealed interface ParameterTarget permits ParameterTarget.Position, ParameterTarget.Named {
        void setNull(int sqlType) throws SQLException;

        void setClob(Clob clob) throws SQLException;

        void setNClob(NClob nclob) throws SQLException;

        String describe();

        record Position(int index, PreparedStatement statement) implements ParameterTarget {
            @Override
            public void setNull(int sqlType) throws SQLException {
                statement.setNull(index, sqlType);
            }

            @Override
            public void setClob(Clob clob) throws SQLException {
                statement.setClob(index, clob);
            }

            @Override
            public void setNClob(NClob nclob) throws SQLException {
                statement.setNClob(index, nclob);
            }

            @Override
            public String describe() {
                return Integer.toString(index);
            }
        }

        record Named(String name, CallableStatement callable) implements ParameterTarget {
            @Override
            public void setNull(int sqlType) throws SQLException {
                callable.setNull(name, sqlType);
            }

            @Override
            public void setClob(Clob clob) throws SQLException {
                callable.setClob(name, clob);
            }

            @Override
            public void setNClob(NClob nclob) throws SQLException {
                callable.setNClob(name, nclob);
            }

            @Override
            public String describe() {
                return name;
            }
        }
    }

    private static @Nullable ParameterTarget parameterTarget(PreparedStatement target, @Nullable Object @Nullable [] arguments) {
        if (arguments == null || arguments.length < 2) {
            return null;
        }
        if (arguments[0] instanceof Integer position) {
            return new ParameterTarget.Position(position, target);
        }
        if (target instanceof CallableStatement callable && arguments[0] instanceof String paramName) {
            return new ParameterTarget.Named(paramName, callable);
        }
        return null;
    }

    /** A statement without parameters: only its connection is the wrapped one. */
    private static Statement plainStatement(Statement target, Connection wrapped) {
        return proxy(Statement.class, (self, method, arguments) -> isGetConnection(method) ? wrapped : forward(target, self, method, arguments));
    }

    private static boolean isGetConnection(Method method) {
        return method.getName().equals("getConnection") && method.getParameterCount() == 0;
    }

    private static <T extends PreparedStatement> T statement(Class<T> type, T target, Connection connection, Connection wrapped, boolean longTextAsClob) {
        List<Clob> made = new ArrayList<>();
        return proxy(type, (self, method, arguments) -> {
            if (method.getDeclaringClass() == Object.class) {
                return forward(target, self, method, arguments);
            }
            if (isGetConnection(method)) {
                return wrapped;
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
            if (arguments != null) {
                ParameterTarget parameter = parameterTarget(target, arguments);
                if (parameter != null) {
                    if (arguments[1] instanceof Reader reader && "setObject".equals(method.getName())) {
                        @Nullable Object[] rewritten = bindObjectReader(arguments, parameter, reader, connection, made, longTextAsClob);
                        return rewritten == null ? null : forward(target, self, method, rewritten);
                    }
                    if (longTextAsClob && bindLongOrStream(method.getName(), arguments, parameter, connection, made)) {
                        return null;
                    }
                    if (arguments[1] instanceof CharSequence text && text.isEmpty()) {
                        Integer nullType = NULL_TYPE_OF_TEXT_SETTER.get(method.getName());
                        if (nullType != null) {
                            Integer explicitType = "setObject".equals(method.getName()) && arguments.length >= 3 ? sqlTypeOf(arguments[2]) : null;
                            parameter.setNull(explicitType != null ? explicitType : nullType);
                            return null;
                        }
                    } else if (!longTextAsClob && arguments[1] instanceof Reader reader
                            && isReaderTextSetter(method.getName())) {
                        @Nullable Object[] rewritten = interceptEmptyReader(method.getName(), arguments, parameter, reader);
                        if (rewritten == null) {
                            return null;
                        }
                        return forward(target, self, method, rewritten);
                    }
                }
            }
            return forward(target, self, method, arguments);
        });
    }

    private static boolean bindLongOrStream(String methodName, @Nullable Object[] arguments, ParameterTarget parameter,
            Connection connection, List<Clob> made) throws SQLException {
        if (arguments[1] instanceof CharSequence text && text.length() > ORACLE_DIRECT_BIND_CHARACTERS) {
            return bindLongText(methodName, arguments, parameter, text.toString(), connection, made);
        }
        if (arguments[1] instanceof Reader reader) {
            return bindReader(methodName, arguments, parameter, reader, connection, made);
        }
        return false;
    }

    private static boolean bindLongText(String methodName, @Nullable Object[] arguments, ParameterTarget parameter, String text,
            Connection connection, List<Clob> made) throws SQLException {
        if ("setNString".equals(methodName) && arguments.length == 2) {
            bindAsNClob(parameter, text, connection, made);
            return true;
        }
        if (("setString".equals(methodName) || "setObject".equals(methodName)) && arguments.length == 2) {
            bindAsClob(parameter, text, connection, made);
            return true;
        }
        if ("setObject".equals(methodName) && (arguments.length == 3 || arguments.length == 4)) {
            Integer sqlType = sqlTypeOf(arguments[2]);
            if (sqlType == null) {
                return false;
            }
            return switch (sqlType) {
                case Types.VARCHAR, Types.LONGVARCHAR, Types.CLOB, Types.CHAR -> {
                    bindAsClob(parameter, text, connection, made);
                    yield true;
                }
                case Types.NVARCHAR, Types.LONGNVARCHAR, Types.NCLOB, Types.NCHAR -> {
                    bindAsNClob(parameter, text, connection, made);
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
    private static @Nullable Object @Nullable [] interceptEmptyReader(String methodName, @Nullable Object[] arguments, ParameterTarget parameter, Reader reader)
            throws SQLException {
        long limit = -1L;
        if (arguments.length == 3) {
            if (!(arguments[2] instanceof Number number)) {
                return arguments;
            }
            limit = number.longValue();
            if (limit < 0L) {
                return arguments;
            }
            if (limit == 0L) {
                parameter.setNull(readerNullType(methodName));
                return null;
            }
        } else if (arguments.length != 2) {
            return arguments;
        }
        int first = firstCharacter(reader, limit, parameter);
        if (first < 0) {
            parameter.setNull(readerNullType(methodName));
            return null;
        }
        return restored(arguments, reader, first, limit, parameter);
    }

    /** The first character of the stream, {@code -1} when it is empty; an empty stream with a declared length is shorter than it. */
    private static int firstCharacter(Reader reader, long limit, ParameterTarget parameter) throws SQLException {
        int first;
        try {
            first = reader.read();
        } catch (IOException failure) {
            throw readFailed(parameter, failure);
        }
        if (first < 0 && limit > 0L) {
            throw endedEarly(parameter);
        }
        return first;
    }

    /** The arguments with the stream as it was before {@code first} was read; one with a declared length fails when it ends before it. */
    private static @Nullable Object[] restored(@Nullable Object[] arguments, Reader reader, int first, long limit, ParameterTarget parameter) throws SQLException {
        PushbackReader whole = new PushbackReader(reader, 1);
        try {
            whole.unread(first);
        } catch (IOException failure) {
            throw readFailed(parameter, failure);
        }
        @Nullable Object[] copy = arguments.clone();
        copy[1] = limit < 0L ? whole : new DeclaredLength(whole, limit);
        return copy;
    }

    private static SQLException readFailed(ParameterTarget parameter, IOException failure) {
        return new SQLException("Failed to read character stream for parameter " + parameter.describe(), failure);
    }

    private static SQLException endedEarly(ParameterTarget parameter) {
        return new SQLException("The character stream for parameter " + parameter.describe() + " ended before its declared length.");
    }

    /** A driver stores what a short stream held (pgjdbc does), so the stream itself fails at an early end. */
    private static final class DeclaredLength extends FilterReader {
        private long remaining;

        DeclaredLength(Reader source, long length) {
            super(source);
            this.remaining = length;
        }

        @Override
        public int read() throws IOException {
            int read = super.read();
            count(read < 0 ? -1 : 1);
            return read;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            count(read);
            return read;
        }

        private void count(int read) throws IOException {
            if (read >= 0) {
                remaining -= read;
            } else if (remaining > 0L) {
                throw new IOException("The character stream ended before its declared length.");
            }
        }
    }

    /**
     * {@code setObject} with a {@link Reader}, as the text setters treat one in either mode: an empty stream is NULL and, for Oracle and a text type, the stream goes as a
     * Clob. Returns the arguments to forward, or {@code null} when the parameter is bound.
     */
    private static @Nullable Object @Nullable [] bindObjectReader(@Nullable Object[] arguments, ParameterTarget parameter, Reader reader, Connection connection,
            List<Clob> made, boolean longTextAsClob) throws SQLException {
        Integer type = arguments.length >= 3 ? sqlTypeOf(arguments[2]) : null;
        if (arguments.length >= 3 && type == null) {
            return arguments;
        }
        long limit = -1L;
        if (arguments.length == 4 && arguments[3] instanceof Number number) {
            limit = number.longValue();
            if (limit < 0L) {
                return arguments;
            }
        }
        int nullType = type != null ? type : Types.LONGVARCHAR;
        if (limit == 0L) {
            parameter.setNull(nullType);
            return null;
        }
        int first = firstCharacter(reader, limit, parameter);
        if (first < 0) {
            parameter.setNull(nullType);
            return null;
        }
        if (longTextAsClob) {
            switch (nullType) {
                case Types.VARCHAR, Types.LONGVARCHAR, Types.CLOB, Types.CHAR -> {
                    bindStream(false, (char) first, reader, limit, parameter, connection, made);
                    return null;
                }
                case Types.NVARCHAR, Types.LONGNVARCHAR, Types.NCLOB, Types.NCHAR -> {
                    bindStream(true, (char) first, reader, limit, parameter, connection, made);
                    return null;
                }
                default -> {
                    // Not a text type: the driver binds the stream.
                }
            }
        }
        return restored(arguments, reader, first, limit, parameter);
    }

    private static boolean bindReader(String methodName, @Nullable Object[] arguments, ParameterTarget parameter, Reader reader,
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
            if (limit == 0L) {
                parameter.setNull(readerNullType(methodName));
                return true;
            }
        } else if (arguments.length != 2) {
            return false;
        }
        int first = firstCharacter(reader, limit, parameter);
        if (first < 0) {
            parameter.setNull(readerNullType(methodName));
            return true;
        }
        bindStream(national, (char) first, reader, limit, parameter, connection, made);
        return true;
    }

    private static void bindStream(boolean national, char first, Reader reader, long limit, ParameterTarget parameter, Connection connection, List<Clob> made)
            throws SQLException {
        Clob clob = national ? connection.createNClob() : connection.createClob();
        try {
            streamToClob(clob, reader, first, limit, parameter);
            if (national) {
                parameter.setNClob((NClob) clob);
            } else {
                parameter.setClob(clob);
            }
            made.add(clob);
        } catch (Throwable failure) {
            try {
                clob.free();
            } catch (Throwable freeFailed) {
                failure.addSuppressed(freeFailed);
            }
            throw failure;
        }
    }

    /**
     * Streams characters into {@code clob} in 8192-char chunks without buffering the entire stream
     * in memory, holding back a trailing high surrogate across chunk boundaries so surrogate pairs
     * are always written together.
     */
    private static void streamToClob(Clob clob, Reader reader, char first, long limit, ParameterTarget parameter) throws SQLException {
        char[] buffer = new char[8192];
        long remaining = limit < 0L ? -1L : limit - 1L;
        boolean hasPendingHigh = false;
        char pendingHigh = 0;
        try (Writer out = clob.setCharacterStream(1L)) {
            if (Character.isHighSurrogate(first) && (limit < 0L || remaining > 0L)) {
                pendingHigh = first;
                hasPendingHigh = true;
            } else {
                out.write(first);
            }
            while (limit < 0L || remaining > 0L) {
                int toRead = limit < 0L ? buffer.length : (int) Math.min(buffer.length, remaining);
                int read = reader.read(buffer, 0, toRead);
                if (read < 0) {
                    break;
                }
                if (read == 0) {
                    continue;
                }
                if (limit >= 0L) {
                    remaining -= read;
                }
                int start = 0;
                if (hasPendingHigh) {
                    hasPendingHigh = false;
                    if (Character.isLowSurrogate(buffer[0])) {
                        out.write(new char[] {pendingHigh, buffer[0]}, 0, 2);
                        start = 1;
                    } else {
                        out.write(pendingHigh);
                    }
                }
                int end = read;
                if (end > start && Character.isHighSurrogate(buffer[end - 1]) && (limit < 0L || remaining > 0L)) {
                    pendingHigh = buffer[end - 1];
                    hasPendingHigh = true;
                    end--;
                }
                if (end > start) {
                    out.write(buffer, start, end - start);
                }
            }
            if (hasPendingHigh) {
                out.write(pendingHigh);
            }
            if (limit >= 0L && remaining > 0L) {
                throw endedEarly(parameter);
            }
        } catch (IOException failure) {
            throw readFailed(parameter, failure);
        }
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

    private static void bindAsClob(ParameterTarget parameter, String text, Connection connection, List<Clob> made) throws SQLException {
        Clob whole = connection.createClob();
        try {
            whole.setString(1, text);
            parameter.setClob(whole);
            made.add(whole);
        } catch (SQLException | RuntimeException failed) {
            try {
                whole.free();
            } catch (SQLException | RuntimeException freeFailed) {
                failed.addSuppressed(freeFailed);
            }
            throw failed;
        }
    }

    private static void bindAsNClob(ParameterTarget parameter, String text, Connection connection, List<Clob> made) throws SQLException {
        NClob whole = connection.createNClob();
        try {
            whole.setString(1, text);
            parameter.setNClob(whole);
            made.add(whole);
        } catch (SQLException | RuntimeException failed) {
            try {
                whole.free();
            } catch (SQLException | RuntimeException freeFailed) {
                failed.addSuppressed(freeFailed);
            }
            throw failed;
        }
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
