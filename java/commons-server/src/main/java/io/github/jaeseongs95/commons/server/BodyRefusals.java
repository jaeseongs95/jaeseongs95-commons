// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Answers of a {@link BodyGuardFilter} in an application of Spring MVC: a refusal becomes an exception that the {@link HandlerExceptionResolver} of the dispatcher renders, so one error advice
 * answers a refused body as it answers a refusal of a handler.
 *
 * <p>Needs {@code org.springframework:spring-webmvc}, which this module does not bring.
 */
public final class BodyRefusals {
    private BodyRefusals() {
    }

    /**
     * Refusals that go to {@code errors}: a body over its limit as the exception of {@code tooLarge}, a {@code Content-Type} or character encoding that is unreadable or not accepted as
     * {@link HttpMediaTypeNotSupportedException} (415), and an invalid form as {@link ErrorResponseException} with status 400.
     *
     * @param errors renders the exceptions
     * @param tooLarge makes the exception of a body over its limit, one for every refusal
     * @return the refusals
     * @throws NullPointerException when an argument is null
     */
    public static BodyGuardFilter.Refusals resolving(HandlerExceptionResolver errors, Supplier<? extends Exception> tooLarge) {
        Objects.requireNonNull(errors, "errors");
        Objects.requireNonNull(tooLarge, "tooLarge");
        return (request, response, status, reason, detail) -> {
            Exception refusal = switch (reason) {
                case BODY_TOO_LARGE -> tooLarge.get();
                case CONTENT_TYPE_UNREADABLE -> new HttpMediaTypeNotSupportedException("Invalid Content-Type: " + detail);
                case CHARSET_UNSUPPORTED -> new HttpMediaTypeNotSupportedException("Unsupported character encoding: " + detail);
                case CONTENT_TYPE_NOT_ACCEPTED -> new HttpMediaTypeNotSupportedException(detail, List.of());
                case FORM_INVALID -> new ErrorResponseException(HttpStatus.BAD_REQUEST);
            };
            errors.resolveException(request, response, null, refusal);
        };
    }
}
