// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.i18n.SimpleLocaleContext;

class RequestLocaleTest {
    @Test
    void returnsBoundLocaleOrEnglishFallback() {
        try {
            LocaleContextHolder.resetLocaleContext();
            assertEquals(Locale.ENGLISH, RequestLocale.current());

            LocaleContextHolder.setLocaleContext(new SimpleLocaleContext(null));
            assertEquals(Locale.ENGLISH, RequestLocale.current());

            LocaleContextHolder.setLocale(Locale.KOREAN);
            assertEquals(Locale.KOREAN, RequestLocale.current());
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }
}
