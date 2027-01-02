// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring;

import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;

import io.github.jaeseongs95.commons.test.FailureText;

/**
 * What a failed start of a Spring Boot application says: {@link FailureText}, with the message of each violated constraint of bound properties, which the binder's exception carries in its errors
 * and not in its own message.
 */
public final class BindFailureText {
    private BindFailureText() {
    }

    /**
     * The messages of {@code failure} and its causes, and of the violations of a failed validation among them.
     *
     * @param failure what was thrown, or {@code null} when nothing was
     * @return the lines; empty for {@code null}
     */
    public static String of(@Nullable Throwable failure) {
        return FailureText.of(failure, cause -> cause instanceof BindValidationException validation
                ? validation.getValidationErrors().getAllErrors().stream().map(error -> String.valueOf(error.getDefaultMessage()))
                : Stream.empty());
    }
}
