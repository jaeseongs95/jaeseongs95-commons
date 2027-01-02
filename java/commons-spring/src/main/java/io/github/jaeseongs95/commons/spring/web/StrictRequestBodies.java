// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.util.Objects;
import java.util.function.Predicate;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.AbstractJacksonHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.PropertyBindingException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks the JSON body of a request before it is bound: a field that the request does not have and a value of the wrong type are refused with the name of the field. A
 * misspelled field would otherwise be left out without a word, and the request would do something else than it says. The check is no setting of the mapper, which an
 * application also uses for answers of other services.
 *
 * <p>Register it as a bean, and name the controller parameters it applies to. Spring MVC finds the advice of request bodies only on a bean with
 * {@code @ControllerAdvice}, which this class carries. It reads the whole body into memory, so a limit on the size of bodies belongs in front of it. Needs Web MVC on the
 * class path.
 */
@ControllerAdvice
public final class StrictRequestBodies extends RequestBodyAdviceAdapter {
    private final JsonMapper json;
    private final Refusal refusal;
    private final Predicate<MethodParameter> applies;

    /**
     * An advice that refuses with the exceptions of the application.
     *
     * @param json the mapper that binds the bodies
     * @param refusal makes the exception of a refused field
     * @param applies the controller parameters whose bodies are checked, such as those of one package
     */
    public StrictRequestBodies(JsonMapper json, Refusal refusal, Predicate<MethodParameter> applies) {
        this.json = Objects.requireNonNull(json, "json");
        this.refusal = Objects.requireNonNull(refusal, "refusal");
        this.applies = Objects.requireNonNull(applies, "applies");
    }

    @Override
    public boolean supports(MethodParameter parameter, Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        return applies.test(parameter) && AbstractJacksonHttpMessageConverter.class.isAssignableFrom(converterType);
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage message, MethodParameter parameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) throws IOException {
        byte[] content = message.getBody().readAllBytes();
        try {
            json.readerFor(json.constructType(targetType)).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(content);
        } catch (PropertyBindingException unknown) {
            throw refusal.unknown(pathOf(unknown), unknown);
        } catch (MismatchedInputException wrong) {
            Class<?> wanted = wrong.getTargetType();
            if (wanted == null || wrong.getPath().isEmpty()) {
                throw unreadable(wrong, message);
            }
            throw refusal.wrongType(pathOf(wrong), wanted.getSimpleName(), wrong);
        } catch (JacksonException malformed) {
            throw unreadable(malformed, message);
        }
        return new CheckedBody(new ByteArrayInputStream(content), message.getHeaders());
    }

    private static HttpMessageNotReadableException unreadable(JacksonException failure, HttpInputMessage message) {
        return new HttpMessageNotReadableException("the body is not the JSON of the request", failure, message);
    }

    // where in the body the failure is, as the caller wrote it: attributes[0].name
    private static String pathOf(JacksonException failure) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference step : failure.getPath()) {
            if (step.getIndex() >= 0) {
                path.append('[').append(step.getIndex()).append(']');
            } else if (step.getPropertyName() != null) {
                path.append(path.isEmpty() ? "" : ".").append(step.getPropertyName());
            }
        }
        return path.toString();
    }

    /** Makes the exceptions of an application for the fields it refuses. */
    public interface Refusal {
        /**
         * The refusal of a field that the request does not have.
         *
         * @param path the path of the field, as the caller wrote it
         * @param cause the failure of the reader
         * @return the exception to throw
         */
        RuntimeException unknown(String path, Exception cause);

        /**
         * The refusal of a value of the wrong type.
         *
         * @param path the path of the field
         * @param typeName the simple name of the type that was wanted
         * @param cause the failure of the reader
         * @return the exception to throw
         */
        RuntimeException wrongType(String path, String typeName, Exception cause);
    }

    // the body that was read for the check, for the converter that binds it
    private record CheckedBody(InputStream content, HttpHeaders headers) implements HttpInputMessage {

        @Override
        public InputStream getBody() {
            return content;
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }
    }
}
