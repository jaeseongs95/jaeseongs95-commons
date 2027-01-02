// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;

import io.github.jaeseongs95.commons.base.Deprecation;
import io.github.jaeseongs95.commons.base.Deprecations;

/**
 * The log of the deprecated settings: when it is made, which an application does when it starts, each deprecated setting that the configuration sets is logged at WARN once,
 * with the release that deprecated it, the major version that removes it and the setting that replaces it. The setting keeps working until then; the log is how an operator
 * learns about it before the upgrade that removes it. An application makes one bean of it with its {@link Deprecations}.
 */
public final class DeprecatedSettingsWarnings {

    private static final Logger LOG = LoggerFactory.getLogger(DeprecatedSettingsWarnings.class);

    private final List<String> warnings;

    /**
     * Logs the deprecated settings that the environment has.
     *
     * @param <K> the type of the kinds of the list
     * @param environment the configuration of the application
     * @param deprecations the deprecated parts of the product, whose names of the kind of settings are property names
     * @param settings the kind of the entries that are settings
     * @throws NullPointerException when an argument is {@code null}
     */
    public <K> DeprecatedSettingsWarnings(Environment environment, Deprecations<K> deprecations, K settings) {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(settings, "settings");
        this.warnings = deprecations.of(settings).stream()
                .filter(deprecated -> environment.containsProperty(deprecated.name()))
                .map(DeprecatedSettingsWarnings::warning)
                .toList();
        warnings.forEach(LOG::warn);
    }

    private static String warning(Deprecation<?> deprecated) {
        return "the setting " + deprecated.name() + " is deprecated since " + deprecated.since() + " and will be removed in " + deprecated.removedIn()
                + ".0.0; use " + deprecated.replacement() + " instead";
    }

    /**
     * What was logged.
     *
     * @return one sentence for each deprecated setting that is set, in the order of the list; unchangeable
     */
    public List<String> warnings() {
        return warnings;
    }
}
