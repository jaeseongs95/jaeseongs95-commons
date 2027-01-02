// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import org.springframework.core.env.CommandLinePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

/**
 * The operands of a command line as they were given: read from the property sources without resolving placeholders, because an operand may hold {@code ${...}} as text
 * and {@link Environment#getProperty(String)} would refuse it as a placeholder that cannot be resolved. Spring Boot names the operands
 * {@code nonOptionArgs} and joins them with commas.
 */
public final class CommandLineOperands {

    private CommandLineOperands() {
    }

    /**
     * All operands as one text, from the first source that has them.
     *
     * @param environment the environment of the application
     * @return the operands joined with commas; empty when there is none, or the environment does not give its sources
     */
    public static String raw(Environment environment) {
        if (environment instanceof ConfigurableEnvironment configurable) {
            for (PropertySource<?> source : configurable.getPropertySources()) {
                Object operands = source.getProperty(CommandLinePropertySource.DEFAULT_NON_OPTION_ARGS_PROPERTY_NAME);
                if (operands != null) {
                    return operands.toString();
                }
            }
        }
        return "";
    }

    /**
     * The first operand, which is the command of a command line tool.
     *
     * @param environment the environment of the application
     * @return the text before the first comma of {@link #raw}; empty when there is no operand
     */
    public static String first(Environment environment) {
        String operands = raw(environment);
        int comma = operands.indexOf(',');
        return comma < 0 ? operands : operands.substring(0, comma);
    }
}
