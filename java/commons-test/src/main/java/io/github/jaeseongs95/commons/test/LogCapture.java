// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.jupiter.api.parallel.Isolated;
import org.slf4j.LoggerFactory;

/**
 * What loggers write while a capture is open, from a level on. Closing it gives each logger its level back and takes the capture off. Needs Logback on the class path of the test
 * (it is not a dependency this module brings).
 *
 * <p>Either open one in a try-with-resources block with {@link #of(org.slf4j.event.Level, Class...)}, or name the classes with {@link Of} on the test class and take a
 * {@code LogCapture} as a parameter of the test.
 */
public final class LogCapture implements AutoCloseable {
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Map<Logger, @Nullable Level> levelsBefore = new LinkedHashMap<>();

    private LogCapture(org.slf4j.event.Level level, Class<?>[] sources) {
        Level from = Level.toLevel(level.name());
        appender.start();
        for (Class<?> source : sources) {
            Logger logger = logger(source.getName());
            levelsBefore.put(logger, logger.getLevel());
            logger.setLevel(from);
            logger.addAppender(appender);
        }
    }

    /**
     * Starts to keep what the loggers of the classes write from {@code level} on.
     *
     * @param level the lowest level kept
     * @param sources the classes whose loggers are captured
     * @return the open capture
     */
    public static LogCapture of(org.slf4j.event.Level level, Class<?>... sources) {
        return new LogCapture(Objects.requireNonNull(level, "level"), sources);
    }

    /** While one thread starts the logging, SLF4J hands other threads a stand-in that is no Logback logger; the lock of the factory waits for the start. */
    private static Logger logger(String name) {
        synchronized (LoggerFactory.class) {
            return (Logger) LoggerFactory.getLogger(name);
        }
    }

    /**
     * The events so far, oldest first.
     *
     * @return immutable copy
     */
    public List<ILoggingEvent> events() {
        synchronized (appender) {
            return List.copyOf(appender.list);
        }
    }

    /**
     * The formatted messages so far, oldest first.
     *
     * @return immutable copy
     */
    public List<String> messages() {
        return events().stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    /** Forgets what was written until now. */
    public void clear() {
        synchronized (appender) {
            appender.list.clear();
        }
    }

    @Override
    public void close() {
        levelsBefore.forEach((logger, before) -> {
            logger.detachAppender(appender);
            logger.setLevel(before);
        });
        appender.stop();
    }

    /**
     * Captures the log of the given classes from the level on, for each test of the class, and puts their loggers back after it. The class runs isolated, because the loggers
     * are shared by the whole JVM.
     */
    @Isolated("changes the level and the appenders of loggers that the whole JVM shares")
    @ExtendWith(Capture.class)
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    public @interface Of {
        /**
         * The classes whose loggers are captured.
         *
         * @return the classes
         */
        Class<?>[] value();

        /**
         * The lowest level kept.
         *
         * @return the level
         */
        org.slf4j.event.Level level();
    }

    /** Starts and ends the capture around each test of a class annotated {@link Of}. */
    static final class Capture implements BeforeEachCallback, AfterEachCallback, ParameterResolver {
        private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(Capture.class);

        @Override
        public void beforeEach(ExtensionContext context) {
            Of request = Objects.requireNonNull(context.getRequiredTestClass().getAnnotation(Of.class));
            context.getStore(NAMESPACE).put(LogCapture.class, new LogCapture(request.level(), request.value()));
        }

        @Override
        public void afterEach(ExtensionContext context) {
            captured(context).close();
        }

        @Override
        public boolean supportsParameter(ParameterContext parameter, ExtensionContext context) {
            return parameter.getParameter().getType() == LogCapture.class;
        }

        @Override
        public Object resolveParameter(ParameterContext parameter, ExtensionContext context) {
            return captured(context);
        }

        private static LogCapture captured(ExtensionContext context) {
            return Objects.requireNonNull(context.getStore(NAMESPACE).get(LogCapture.class, LogCapture.class));
        }
    }
}
