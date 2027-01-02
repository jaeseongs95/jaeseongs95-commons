// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the module promises to every other one: a secret stays out of texts and failure summaries, and a digest and a UTC time each have one form. */
@VeridgerKind("UNIT")
class BaseContractTest {
    @Test
    @ResourceLock(Resources.TIME_ZONE)
    @VeridgerCase("CF-TC-UNIT-0001")
    void aSecretStaysOutOfTextsAndDigestsAndUtcTimesHaveOneForm() {
        SecretValue secret = SecretValue.of("abc");
        assertEquals("SecretValue[redacted]", secret.toString());
        SafeFailure failure = SafeFailure.capture(new IllegalStateException("password=hunter2", new IllegalArgumentException("hunter2")));
        assertFalse(ThrowableProxyUtil.asString(new ThrowableProxy(failure)).contains("hunter2"));
        assertFalse(failure.toString().contains("hunter2"));

        // FIPS 180-4's vector of "abc": lower-case hex, whether the input is a text or its bytes.
        String digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        assertEquals(digest, Digests.sha256Hex("abc"));
        assertEquals(digest, Digests.sha256Hex("abc".getBytes(StandardCharsets.UTF_8)));

        TimeZone before = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
            Instant instant = Instant.parse("2026-01-02T03:04:05Z");
            Timestamps millis = new Timestamps(ChronoUnit.MILLIS);
            assertEquals("2026-01-02T03:04:05.000Z", millis.format(instant));
            assertEquals("2026-01-02T03:04:05.000Z", millis.format(millis.toTimestamp(instant)));
        } finally {
            TimeZone.setDefault(before);
        }
    }
}
