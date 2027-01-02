// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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
    /** Each logger whose level was changed, with the level it had before the first change. */
    private final Map<Logger, @Nullable Level> levelsBefore = new LinkedHashMap<>();
    private final Set<Logger> appendedTo = new LinkedHashSet<>();

    private LogCapture() {
        appender.start();
    }

    private void level(Logger logger, org.slf4j.event.Level level) {
        // A logger named twice keeps the level it had at first: the second look would see the level just set.
        if (!levelsBefore.containsKey(logger)) {
            levelsBefore.put(logger, logger.getLevel());
        }
        logger.setLevel(Level.toLevel(level.name()));
    }

    private void append(Logger logger) {
        appendedTo.add(logger);
        logger.addAppender(appender);
    }

    /**
     * Starts to keep what the loggers of the classes write from {@code level} on.
     *
     * @param level the lowest level kept
     * @param sources the classes whose loggers are captured
     * @return the open capture
     */
    public static LogCapture of(org.slf4j.event.Level level, Class<?>... sources) {
        Objects.requireNonNull(level, "level");
        LogCapture capture = new LogCapture();
        for (Class<?> source : sources) {
            Logger logger = logger(source.getName());
            capture.level(logger, level);
            capture.append(logger);
        }
        return capture;
    }

    /**
     * Sets a level on each named logger and keeps what reaches the root logger: what those loggers and every other logger that passes its events on write. For a test of what a
     * whole program logs, such as that no log line holds a secret.
     *
     * @param levels the level of each logger by its name, such as a package
     * @return the open capture
     */
    public static LogCapture ofLoggers(Map<String, org.slf4j.event.Level> levels) {
        LogCapture capture = new LogCapture();
        levels.forEach((name, level) -> capture.level(logger(name), level));
        capture.append(logger(org.slf4j.Logger.ROOT_LOGGER_NAME));
        return capture;
    }

    /**
     * The Logback logger of this name. While one thread starts the logging, SLF4J hands other threads a stand-in that is no Logback logger; it starts the logging holding the
     * lock of {@link LoggerFactory}, so taking that lock waits for the start.
     *
     * @param name the logger name
     * @return the logger
     */
    public static Logger logger(String name) {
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
        appendedTo.forEach(logger -> logger.detachAppender(appender));
        levelsBefore.forEach(Logger::setLevel);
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
            Of request = annotation(context.getRequiredTestClass());
            context.getStore(NAMESPACE).put(LogCapture.class, LogCapture.of(request.level(), request.value()));
        }

        /** The annotation of the class, or of a class around it: a nested test class is a test of the one that is annotated. */
        private static Of annotation(Class<?> testClass) {
            for (Class<?> type = testClass; type != null; type = type.getEnclosingClass()) {
                Of found = type.getAnnotation(Of.class);
                if (found != null) {
                    return found;
                }
            }
            throw new IllegalStateException("no @LogCapture.Of on " + testClass + " or a class around it");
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
