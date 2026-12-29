// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.util.Locale;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * The language of the request being answered. Spring's {@code DispatcherServlet} puts the locale its {@code LocaleResolver} chose (Accept-Language, else
 * {@code spring.web.locale}) into {@link LocaleContextHolder}; this reads it. The server's own default locale is never used: nothing assumes the language of the
 * machine it runs on. Where no request is being answered (no locale context), the answer is English, the catalogs' source language.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class RequestLocale {
    public static Locale current() {
        LocaleContext context = LocaleContextHolder.getLocaleContext();
        Locale locale = context == null ? null : context.getLocale();
        return locale == null ? Locale.ENGLISH : locale;
    }
}
