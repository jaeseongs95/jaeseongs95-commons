// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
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

    /** The entries of a property that lists them with commas; {@code fallback} when the property is not given, none when it is empty. */
    List<String> list(String name, List<String> fallback) {
        return property(name).map(value -> Stream.of(value.split(",")).map(String::strip).filter(entry -> !entry.isEmpty()).toList()).getOrElse(fallback);
    }
}
