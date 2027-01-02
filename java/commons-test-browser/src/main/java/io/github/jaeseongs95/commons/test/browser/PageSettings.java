// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What the pages of a {@link DevToolsBrowser} are told about the person and the machine. There are no defaults: the consuming project states them once.
 *
 * @param locale the locale of the browser, such as {@code en-US}
 * @param acceptLanguage the {@code Accept-Language} header of the requests of a page
 * @param timeZone the IANA id of the time zone of a page
 * @param violationsGlobal the name of the property of {@code window} under which a page keeps the violations of its content security policy: a name that no page under test uses
 */
public record PageSettings(String locale, String acceptLanguage, String timeZone, String violationsGlobal) {

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");

    /**
     * Validates.
     *
     * @throws NullPointerException when a component is null
     * @throws IllegalArgumentException when a component is blank, or {@code violationsGlobal} is no JavaScript identifier
     */
    public PageSettings {
        requireText(locale, "locale");
        requireText(acceptLanguage, "acceptLanguage");
        requireText(timeZone, "timeZone");
        Objects.requireNonNull(violationsGlobal, "violationsGlobal");
        if (!IDENTIFIER.matcher(violationsGlobal).matches()) {
            throw new IllegalArgumentException("not a JavaScript identifier: " + violationsGlobal);
        }
    }

    /**
     * These settings in another language.
     *
     * @param otherLocale the locale of the browser
     * @param otherAcceptLanguage the {@code Accept-Language} header
     * @return the changed copy
     */
    public PageSettings withLanguage(String otherLocale, String otherAcceptLanguage) {
        return new PageSettings(otherLocale, otherAcceptLanguage, timeZone, violationsGlobal);
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException("The " + name + " is blank.");
        }
    }
}
