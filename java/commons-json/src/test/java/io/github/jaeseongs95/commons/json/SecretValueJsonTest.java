// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.jaeseongs95.commons.base.SecretValue;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * A secret is refused by a JSON writer and does not appear in a log line. The one JSON use is reading what a person typed (a key registration form, for example). The
 * shared mapper ({@link Json#MAPPER}) and a plain one are both tried: neither writes the value, and neither writes a masked stand-in that could be read back as a new secret.
 */
@VeridgerKind("SEC")
class SecretValueJsonTest {
    private static final String TEXT = "hunter2-token-value";

    private record Registration(String name, SecretValue secret) {
    }

    private static List<JsonMapper> mappers() {
        return List.of(Json.MAPPER, JsonMapper.builder().build());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0116")
    void aJsonWriterRefusesASecretWhateverHoldsIt() {
        SecretValue secret = SecretValue.of(TEXT);
        for (JsonMapper mapper : mappers()) {
            for (Object holder : new Object[] {secret, new Registration("jev", secret), List.of(secret), Map.of("k", secret)}) {
                JacksonException refused = assertThrows(JacksonException.class, () -> mapper.writeValueAsString(holder), holder.getClass().getName());
                assertFalse(String.valueOf(refused.getMessage()).contains("hunter2"), "the refusal does not carry the value");
                assertFalse(String.valueOf(refused.getOriginalMessage()).contains("hunter2"));
            }
            assertThrows(RuntimeException.class, () -> mapper.valueToTree(new Registration("jev", secret)));
            assertThrows(JacksonException.class, () -> mapper.writeValueAsBytes(secret));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0117")
    void aSecretTypedByAPersonIsReadFromAJsonString() {
        for (JsonMapper mapper : mappers()) {
            Registration read = mapper.readValue("{\"name\":\"jev\",\"secret\":\"" + TEXT + "\"}", Registration.class);
            assertEquals("jev", read.name());
            assertEquals(TEXT, new String(read.secret().reveal()));
            assertFalse(read.toString().contains("hunter2"));
        }
    }

    /**
     * An empty text on the wire is read, not refused by the reader: the field is for the request's own validation to refuse. What is tested here is the reader's half: the empty value
     * is read as an empty value, it never becomes a secret with content, and no other way makes an empty secret.
     */
    @Test
    @VeridgerCase("CF-TC-SEC-0118")
    void anEmptySecretOnTheWireIsReadAsEmptyAndLeftToTheValidationOfTheRequest() {
        for (JsonMapper mapper : mappers()) {
            Registration read = mapper.readValue("{\"name\":\"jev\",\"secret\":\"\"}", Registration.class);
            assertEquals(0, read.secret().length());
            assertEquals("SecretValue[redacted]", read.secret().toString());
        }
        assertThrows(IllegalArgumentException.class, () -> SecretValue.of(""), "no other way makes an empty secret");
        assertThrows(IllegalArgumentException.class, () -> SecretValue.ofBytes(new byte[0]));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0119")
    void theLogLineOfASecretHasNoValue() {
        Registration holder = new Registration("jev", SecretValue.of(TEXT));
        assertFalse(holder.toString().contains("hunter2"), holder.toString());

        Logger logger = (Logger) LoggerFactory.getLogger("commons.secret.value.test");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            logger.warn("holder {}", holder);
        } finally {
            logger.detachAppender(appender);
        }
        assertEquals(List.of("holder Registration[name=jev, secret=SecretValue[redacted]]"), appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
    }
}
