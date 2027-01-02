// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.gradle.api.GradleException;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;

/**
 * How a consuming build names its settings. A plugin reads them as Gradle properties (gradle.properties, or {@code -P}), so they are there when the plugin is applied, before a build script
 * configures anything. The names start with the property {@code commons.propertyPrefix}, by default {@code commons}; environment variables start with {@code commons.environmentPrefix}, by
 * default the property prefix in upper case with {@code _} for every other character.
 */
record ConsumerSettings(ProviderFactory providers) {
    static final String PROPERTY_PREFIX = "commons.propertyPrefix";
    static final String ENVIRONMENT_PREFIX = "commons.environmentPrefix";

    /** The first part of the names of the consumer's properties. */
    String prefix() {
        return providers.gradleProperty(PROPERTY_PREFIX).getOrElse("commons");
    }

    /** The first part of the names of the consumer's environment variables. */
    String environmentPrefix() {
        return providers.gradleProperty(ENVIRONMENT_PREFIX).getOrElse(prefix().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_"));
    }

    /** The full name of a property: {@code <prefix>.<name>}. */
    String name(String name) {
        return prefix() + "." + name;
    }

    /** The full name of an environment variable: {@code <PREFIX>_<name>}. */
    String variable(String name) {
        return environmentPrefix() + "_" + name;
    }

    /** The value of the property {@code <prefix>.<name>}. */
    Provider<String> property(String name) {
        return providers.gradleProperty(name(name));
    }

    /** {@code <prefix>.<name>} as {@code true} or {@code false}; anything else fails, so that a misspelled switch is not read as off. */
    boolean flag(String name, boolean fallback) {
        String value = property(name).getOrNull();
        if (value == null) {
            return fallback;
        }
        if (!value.equals("true") && !value.equals("false")) {
            throw new GradleException(name(name) + " must be true or false, not '" + value + "'");
        }
        return value.equals("true");
    }

    /** {@code <prefix>.<name>} as a whole number of at least 1. */
    int positiveInt(String name, int fallback) {
        String value = property(name).getOrNull();
        if (value == null) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(value.strip());
            if (parsed >= 1) {
                return parsed;
            }
        } catch (NumberFormatException notANumber) {
            throw new GradleException(name(name) + " must be a positive whole number, not '" + value + "'", notANumber);
        }
        throw new GradleException(name(name) + " must be a positive whole number, not '" + value + "'");
    }

    /** {@code <prefix>.<name>} as a whole number of at least {@code minimum}. */
    long wholeNumber(String name, long minimum, long fallback) {
        String value = property(name).getOrNull();
        if (value == null) {
            return fallback;
        }
        String refusal = name(name) + " must be a whole number of at least " + minimum + ", not '" + value + "'";
        try {
            long parsed = Long.parseLong(value.strip());
            if (parsed >= minimum) {
                return parsed;
            }
        } catch (NumberFormatException notANumber) {
            throw new GradleException(refusal, notANumber);
        }
        throw new GradleException(refusal);
    }

    /** The words of a property that separates them with white space (compiler arguments hold commas); none when it is not given. */
    List<String> words(String name) {
        return property(name).map(value -> Stream.of(value.split("\\s+")).filter(word -> !word.isEmpty()).toList()).getOrElse(List.of());
    }

    /** The entries of a property that lists them with commas; {@code fallback} when the property is not given, none when it is empty. */
    List<String> list(String name, List<String> fallback) {
        return property(name).map(value -> Stream.of(value.split(",")).map(String::strip).filter(entry -> !entry.isEmpty()).toList()).getOrElse(fallback);
    }
}
