// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web.inertia;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.Nullable;

import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.View;
import org.springframework.web.servlet.view.UrlBasedViewResolver;

/**
 * Makes every view name of a handler the name of a page; the prefixes {@code redirect:} and {@code forward:} keep the meaning Spring MVC gives them. Its order is before
 * that of the view resolvers Spring Boot adds.
 */
public final class InertiaViewResolver extends UrlBasedViewResolver {
    private final InertiaPages pages;

    /**
     * A resolver of the pages.
     *
     * @param pages writes the pages
     */
    public InertiaViewResolver(InertiaPages pages) {
        this.pages = Objects.requireNonNull(pages, "pages");
        setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
    }

    // the check of the parent for a class of views is left out: loadView makes every view
    @Override
    protected void initApplicationContext() {
        // nothing to prepare
    }

    // a page is made for the language of its request, and the cache of the parent keeps one view for each name alone
    @Override
    public boolean isCache() {
        return false;
    }

    @Override
    protected View loadView(String viewName, Locale locale) {
        return new PageView(viewName, locale, pages);
    }

    private static final class PageView implements View {
        private final String component;
        private final Locale locale;
        private final InertiaPages pages;

        private PageView(String component, Locale locale, InertiaPages pages) {
            this.component = component;
            this.locale = locale;
            this.pages = pages;
        }

        // named, because the content negotiation of Spring passes over a view that does not tell its type
        @Override
        public String getContentType() {
            return MediaType.TEXT_HTML_VALUE;
        }

        @Override
        public void render(@Nullable Map<String, ?> model, HttpServletRequest request, HttpServletResponse response) throws IOException {
            if (pages.outdated(request)) {
                response.setStatus(HttpStatus.CONFLICT.value());
                response.setHeader(InertiaPages.INERTIA_LOCATION, InertiaPages.address(request));
                response.addHeader(HttpHeaders.VARY, pages.vary());
                return;
            }
            InertiaPages.Rendered page = pages.render(component, model == null ? Map.of() : model, request, locale);
            page.headers().forEach((String name, List<String> values) -> values.forEach(value -> response.addHeader(name, value)));
            String cacheControl = page.headers().getCacheControl();
            if (cacheControl != null) {
                // one value: the error page of the container finds the header of the first answer already there
                response.setHeader(HttpHeaders.CACHE_CONTROL, cacheControl);
            }
            response.setContentType(page.type().toString());
            response.getWriter().write(page.body());
        }
    }
}
