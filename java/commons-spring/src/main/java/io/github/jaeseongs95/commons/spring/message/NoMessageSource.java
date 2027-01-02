// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import java.util.Locale;

import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.NoSuchMessageException;

/**
 * The message source of a program that has no message bundle: every code is unknown and a default message is returned as it is.
 *
 * <p>A context makes a {@code DelegatingMessageSource} when no {@code messageSource} bean is defined, and that class enumerates every locale of the JDK when it is first used, which
 * costs a short-lived program a large part of its start. This class has no such state. {@link NoMessageSourceConfiguration} registers it.
 */
public final class NoMessageSource implements MessageSource {

    /** Creates the message source. */
    public NoMessageSource() {
    }

    @Override
    public @Nullable String getMessage(String code, Object @Nullable [] args, @Nullable String defaultMessage, @Nullable Locale locale) {
        return defaultMessage;
    }

    @Override
    public String getMessage(String code, Object @Nullable [] args, @Nullable Locale locale) {
        throw unknown(code, locale);
    }

    @Override
    public String getMessage(MessageSourceResolvable resolvable, @Nullable Locale locale) {
        String defaultMessage = resolvable.getDefaultMessage();
        if (defaultMessage != null) {
            return defaultMessage;
        }
        String[] codes = resolvable.getCodes();
        throw unknown(codes == null || codes.length == 0 ? "" : codes[codes.length - 1], locale);
    }

    private static NoSuchMessageException unknown(String code, @Nullable Locale locale) {
        return locale == null ? new NoSuchMessageException(code) : new NoSuchMessageException(code, locale);
    }
}
