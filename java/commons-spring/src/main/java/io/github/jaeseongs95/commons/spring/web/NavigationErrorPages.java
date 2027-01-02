// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.Nullable;

import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.ModelAndView;

/**
 * The error page for a standard Spring MVC exception that a browser meets: a path that does not exist, a method a page does not take, a parameter that is missing or of the
 * wrong type. The handlers of Spring answer these with a problem detail only, so this resolver has to run before them; the application puts it in front of the list of
 * resolvers. The page gets the headers of the exception (such as {@code Allow}) and the model {@code status}, {@code code}, {@code detail} and {@code traceId}
 * ({@code null}). Any other exception and any request it does not apply to are left to the next resolver. Needs Web MVC on the class path.
 */
public final class NavigationErrorPages implements HandlerExceptionResolver {
    private final String view;
    private final LocaleResolver locales;
    private final MessageSource messages;
    private final Function<HttpStatusCode, String> codeOfStatus;
    private final Function<String, @Nullable String> messageKeyOfCode;
    private final Predicate<HttpServletRequest> applies;

    /**
     * A resolver that answers with a view of the application.
     *
     * @param view the name of the error view
     * @param locales gives the language of a request
     * @param messages the sentences of the application
     * @param codeOfStatus the code of a problem that carries none in its property {@code code}
     * @param messageKeyOfCode the message key of the sentence of a code, {@code null} to show the detail of the problem
     * @param applies the requests that get a page, such as the navigations inside the dispatcher ({@link BrowserNavigation})
     */
    public NavigationErrorPages(String view, LocaleResolver locales, MessageSource messages, Function<HttpStatusCode, String> codeOfStatus,
            Function<String, @Nullable String> messageKeyOfCode, Predicate<HttpServletRequest> applies) {
        this.view = Objects.requireNonNull(view, "view");
        this.locales = Objects.requireNonNull(locales, "locales");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.codeOfStatus = Objects.requireNonNull(codeOfStatus, "codeOfStatus");
        this.messageKeyOfCode = Objects.requireNonNull(messageKeyOfCode, "messageKeyOfCode");
        this.applies = Objects.requireNonNull(applies, "applies");
    }

    @Override
    public @Nullable ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response, @Nullable Object handler, Exception failure) {
        if (!applies.test(request)) {
            return null;
        }
        return switch (failure) {
            case ErrorResponse standard -> {
                standard.getHeaders().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
                yield page(standard.getStatusCode(), standard.getBody(), request);
            }
            case TypeMismatchException mismatch -> page(HttpStatus.BAD_REQUEST, ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, mismatch.getMessage()),
                    request);
            default -> null;
        };
    }

    private ModelAndView page(HttpStatusCode status, ProblemDetail problem, HttpServletRequest request) {
        Map<String, Object> properties = problem.getProperties();
        Object own = properties == null ? null : properties.get("code");
        String code = own == null ? codeOfStatus.apply(status) : own.toString();
        Locale locale = locales.resolveLocale(request);
        String key = messageKeyOfCode.apply(code);
        String detail = key == null ? problem.getDetail() : messages.getMessage(key, null, problem.getDetail(), locale);
        Map<String, @Nullable Object> model = new LinkedHashMap<>();
        model.put("status", status.value());
        model.put("code", code);
        model.put("detail", detail);
        model.put("traceId", null);
        return new ModelAndView(view, model, status);
    }
}
