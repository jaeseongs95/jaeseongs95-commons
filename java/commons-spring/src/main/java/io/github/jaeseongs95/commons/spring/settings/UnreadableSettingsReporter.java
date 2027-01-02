// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.settings;

import java.util.Locale;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringBootExceptionReporter;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.StandardEnvironment;

/**
 * Reports a start that a settings file stopped ({@link UnreadableSettingsException}): the file, the line and the reason, without a stack trace. The settings are read before Spring
 * Boot configures the logging ({@code logging.config} is one of them), and the logging of that moment writes to the standard output, where a script takes the answer of a command.
 * So the reporter configures the logging itself, with the configuration of the application, which says where the report goes.
 *
 * <p>An application makes a subclass with a constructor without arguments that gives its own names, and registers that subclass in its {@code META-INF/spring.factories}. Its
 * message bundle, in UTF-8, has under the key prefix: {@code unreadable} (arguments: 0 the file, 1 the reason), {@code unreadable.line} (also 2 the line),
 * {@code unreadable.lines} (also 3 the first line of the part) and {@code problem.<name>} for each {@link UnreadableSettingsException.Problem}.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public abstract class UnreadableSettingsReporter implements SpringBootExceptionReporter {

    private final String loggingConfig;
    private final String messageBasename;
    private final String messageKeyPrefix;

    /**
     * Creates a reporter with the names of the application.
     *
     * @param loggingConfig the location of the logging configuration of the report, such as {@code classpath:settings-failure-logback.xml}
     * @param messageBasename the base name of the message bundle
     * @param messageKeyPrefix the start of the message keys, without the last dot
     * @throws NullPointerException when an argument is null
     */
    protected UnreadableSettingsReporter(String loggingConfig, String messageBasename, String messageKeyPrefix) {
        this.loggingConfig = Objects.requireNonNull(loggingConfig, "loggingConfig");
        this.messageBasename = Objects.requireNonNull(messageBasename, "messageBasename");
        this.messageKeyPrefix = Objects.requireNonNull(messageKeyPrefix, "messageKeyPrefix");
    }

    @Override
    public final boolean reportException(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnreadableSettingsException unreadable) {
                LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
                logging.initialize(new LoggingInitializationContext(new StandardEnvironment()), loggingConfig, null);
                Logger log = LoggerFactory.getLogger(getClass());
                log.error("{}", text(unreadable, LocaleContextHolder.getLocale()));
                return true;
            }
        }
        return false;
    }

    private String text(UnreadableSettingsException unreadable, Locale locale) {
        // made with new: the start failed before there is a container to take a MessageSource from
        ResourceBundleMessageSource bundles = new ResourceBundleMessageSource();
        bundles.setBasename(messageBasename);
        bundles.setDefaultEncoding("UTF-8");
        bundles.setFallbackToSystemLocale(false);
        String why = bundles.getMessage(messageKeyPrefix + ".problem." + unreadable.problem(), null, locale);
        int line = unreadable.line();
        int start = unreadable.startLine();
        String key = line == 0 ? ".unreadable" : start == 0 || start == line ? ".unreadable.line" : ".unreadable.lines";
        return bundles.getMessage(messageKeyPrefix + key, new Object[] {unreadable.file(), why, Integer.toString(line), Integer.toString(start)}, locale);
    }
}
