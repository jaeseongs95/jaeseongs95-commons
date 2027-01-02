// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class NavigationErrorPagesTest {

    private final NavigationErrorPages pages = pages();

    private static NavigationErrorPages pages() {
        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("page.HTTP_405", Locale.ENGLISH, "Use the page instead.");
        messages.addMessage("page.HTTP_405", Locale.KOREAN, "화면에서 진행하세요.");
        messages.addMessage("page.HTTP_400", Locale.ENGLISH, "The request could not be read.");
        AcceptHeaderLocaleResolver locales = new AcceptHeaderLocaleResolver();
        locales.setDefaultLocale(Locale.ENGLISH);
        locales.setSupportedLocales(List.of(Locale.ENGLISH, Locale.KOREAN));
        Map<String, String> keys = Map.of("HTTP_405", "page.HTTP_405", "HTTP_400", "page.HTTP_400");
        return new NavigationErrorPages("error", locales, messages, status -> "HTTP_" + status.value(), keys::get, BrowserNavigation::navigates);
    }

    private static MockHttpServletRequest request(String accept) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept", accept);
        return request;
    }

    // TODO-CASE A standard exception becomes the error view with its status, headers, the code of its problem or status and the sentence of that code in the language.
    @Test
    void standardExceptionsAreThePage() {
        MockHttpServletResponse allowed = new MockHttpServletResponse();
        MockHttpServletRequest korean = request("text/html,*/*;q=0.8");
        korean.addHeader("Accept-Language", "ko");
        ModelAndView method = Objects.requireNonNull(pages.resolveException(korean, allowed, null,
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST"))));
        assertThat(method.getViewName()).isEqualTo("error");
        assertThat(method.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(method.getModel()).containsEntry("status", 405).containsEntry("code", "HTTP_405").containsEntry("detail", "화면에서 진행하세요.")
                .containsKey("traceId");
        assertThat(method.getModel()).extractingByKey("traceId").isNull();
        assertThat(allowed.getHeader("Allow")).isEqualTo("GET, POST");

        ProblemDetail own = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Not for this identity.");
        own.setProperty("code", "FORBIDDEN");
        ModelAndView forbidden = Objects.requireNonNull(pages.resolveException(request("text/html"), new MockHttpServletResponse(), null,
                new ErrorResponseException(HttpStatus.FORBIDDEN, own, null)));
        assertThat(forbidden.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(forbidden.getModel()).containsEntry("code", "FORBIDDEN").containsEntry("detail", "Not for this identity.");

        ModelAndView mismatch = Objects.requireNonNull(pages.resolveException(request("text/html"), new MockHttpServletResponse(), null,
                new TypeMismatchException("yes", Boolean.class)));
        assertThat(mismatch.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(mismatch.getModel()).containsEntry("status", 400).containsEntry("code", "HTTP_400").containsEntry("detail", "The request could not be read.");
    }

    // TODO-CASE A request the resolver does not apply to and any other exception are left to the next resolver.
    @Test
    void otherFailuresAreLeft() {
        ErrorResponseException notFound = new ErrorResponseException(HttpStatus.NOT_FOUND);

        assertThat(pages.resolveException(request("application/json"), new MockHttpServletResponse(), null, notFound)).isNull();
        assertThat(pages.resolveException(request("text/html"), new MockHttpServletResponse(), null, new IllegalStateException("not standard"))).isNull();
    }
}
