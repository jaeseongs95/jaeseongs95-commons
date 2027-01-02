// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName.Form;

/**
 * The options of a command line that name a secret of an application, which a command line must not carry. An option is compared as Spring Boot compares a property name
 * ({@link ConfigurationPropertyName#adapt(CharSequence, char)} and its {@code equals}: case, dashes and other characters that are no letter or digit make no
 * difference), so every spelling that Spring Boot binds to a secret is found. The value of an option is never looked at. The setting Spring Boot reads a whole JSON
 * object of settings from, {@code spring.application.json}, is refused too, as it can carry every one of these secrets.
 *
 * @param named the properties that hold a secret, each reported as written here
 * @param cliOnly further option names that give a secret, each mapped to the name it is reported by
 * @param ancestor the property under which one secret is configured for each of any number of ids
 * @param lastElement the last element of such a secret's name: {@code <ancestor>.<id>.<lastElement>}
 */
public record SecretOptionNames(Set<String> named, Map<String, String> cliOnly, String ancestor, String lastElement) {
    private static final ConfigurationPropertyName JSON_SETTINGS = ConfigurationPropertyName.of("spring.application.json");

    /**
     * Copies the names and checks that each is a property name.
     *
     * @throws org.springframework.boot.context.properties.source.InvalidConfigurationPropertyNameException when a name of a property is not in the canonical form of Spring
     *     Boot (lower case, elements of letters, digits and dashes, joined by dots)
     */
    public SecretOptionNames {
        named = Set.copyOf(named);
        cliOnly = Map.copyOf(cliOnly);
        named.forEach(ConfigurationPropertyName::of);
        cliOnly.keySet().forEach(ConfigurationPropertyName::of);
        ConfigurationPropertyName.of(ancestor);
        ConfigurationPropertyName.of(lastElement);
    }

    /**
     * The secret that an option names, or the setting that can carry one.
     *
     * @param option the name of an option as {@code ApplicationArguments#getOptionNames} gives it, without the dashes
     * @return {@code spring.application.json}, the reported name of a command line secret, {@code <ancestor>.<id>.<lastElement>} for a secret of an id, or the named
     *     property; empty when the option is none of them
     */
    public Optional<String> refused(String option) {
        ConfigurationPropertyName given = ConfigurationPropertyName.adapt(Objects.requireNonNull(option, "option"), '.');
        if (JSON_SETTINGS.equals(given)) {
            return Optional.of(JSON_SETTINGS.toString());
        }
        Optional<String> commandLine = cliOnly.entrySet().stream().filter(entry -> ConfigurationPropertyName.of(entry.getKey()).equals(given)).map(Map.Entry::getValue)
                .findFirst();
        if (commandLine.isPresent()) {
            return commandLine;
        }
        ConfigurationPropertyName registrations = ConfigurationPropertyName.of(ancestor);
        // an id is at least one element between the ancestor and the last element
        if (registrations.isAncestorOf(given) && given.getNumberOfElements() > registrations.getNumberOfElements() + 1
                && ConfigurationPropertyName.of(lastElement).getLastElement(Form.UNIFORM).equals(given.getLastElement(Form.UNIFORM))) {
            return Optional.of(ancestor + ".<id>." + lastElement);
        }
        return named.stream().filter(name -> ConfigurationPropertyName.of(name).equals(given)).findFirst();
    }
}
