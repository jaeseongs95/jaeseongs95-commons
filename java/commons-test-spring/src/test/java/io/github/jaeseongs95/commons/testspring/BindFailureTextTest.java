// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.validation.ValidationBindHandler;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.validation.Validator;
import org.veridger.adapter.junit5.VeridgerKind;

import lombok.Getter;
import lombok.Setter;

/** A failed validation of bound properties says every violated constraint. */
@VeridgerKind("UNIT")
class BindFailureTextTest {

    @Getter
    @Setter
    static class Settings {
        private int port;
    }

    // TODO-CASE The text of a failed start holds the message of each violated constraint of bound properties.
    @Test
    void theViolatedConstraintsAreTold() {
        Validator validator = Validator.forInstanceOf(Settings.class, (_, errors) -> errors.reject("port", "the port is wrong"));
        Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("server.port", "1")));

        BindException failure = assertThrows(BindException.class, () -> binder.bind("server", Bindable.of(Settings.class), new ValidationBindHandler(validator)));

        assertTrue(BindFailureText.of(failure).contains("\nthe port is wrong\n"), () -> BindFailureText.of(failure));
        assertEquals("plain\n", BindFailureText.of(new IllegalStateException("plain")));
        assertEquals("", BindFailureText.of(null));
    }
}
