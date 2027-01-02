// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** A secret without a terminal is the next line of the stream; no refusal holds any of it. */
@VeridgerKind("UNIT")
class StdinSecretInputTest {

    private static StdinSecretInput input(InputStream stream) {
        return new StdinSecretInput(stream, 1024, LineInput.Bom.KEEP);
    }

    private static char @Nullable [] read(String text) {
        return input(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))).read("never shown");
    }

    // TODO-CASE The first line is the secret: LF or CRLF is not part of it, and a last line without a line end is accepted.
    @ParameterizedTest
    @ValueSource(strings = {"secret-value\n", "secret-value\r\n", "secret-value"})
    void theFirstLineWithoutItsLineEnd(String text) {
        assertArrayEquals("secret-value".toCharArray(), read(text));
    }

    // TODO-CASE Only the first line is read, so that two secrets can follow each other on one standard input.
    @Test
    void nothingBeyondTheFirstLineIsConsumed() throws IOException {
        InputStream stream = new ByteArrayInputStream("first\nsecond\nthird".getBytes(StandardCharsets.UTF_8));
        StdinSecretInput input = input(stream);

        assertArrayEquals("first".toCharArray(), input.read("p"));
        assertEquals("second\nthird".length(), stream.available());
        assertArrayEquals("second".toCharArray(), input.read("p"));
    }

    // TODO-CASE UTF-8 text, spaces inside and a CR inside the line are kept; only the end of the line is cut.
    @Test
    void textIsKeptAsItIs() {
        assertArrayEquals("päss 한글 😀".toCharArray(), read("päss 한글 😀\n"));
        assertArrayEquals("a\rb".toCharArray(), read("a\rb\n"));
    }

    // TODO-CASE An empty line is an empty secret and the end of the input without a byte is null.
    @Test
    void emptyAndEnd() {
        assertArrayEquals(new char[0], read("\nnext"));
        assertArrayEquals(new char[0], read("\r\n"));
        assertNull(read(""));
    }

    // TODO-CASE A line above the limit of the caller is refused as too long and the refusal holds none of it.
    @Test
    void aLongLineIsRefused() {
        String longest = "x".repeat(1024);
        char[] secret = read(longest + "\n");
        assertEquals(1024, secret == null ? -1 : secret.length);

        SecretInputException refused = assertThrows(SecretInputException.class, () -> read(longest + "y\n"));
        assertEquals(SecretInputException.Reason.TOO_LONG, refused.reason());
        assertNull(refused.failureType());
        assertNull(refused.getCause());
        assertFalse(refused.getMessage().contains("xxx"));
    }

    // TODO-CASE Bytes that are not UTF-8 are refused without the text.
    @Test
    void invalidUtf8IsRefused() {
        byte[] bytes = {'a', (byte) 0xC3, (byte) 0x28, '\n'};

        SecretInputException refused = assertThrows(SecretInputException.class, () -> input(new ByteArrayInputStream(bytes)).read("p"));
        assertEquals(SecretInputException.Reason.NOT_UTF8, refused.reason());
        assertNull(refused.getCause());
    }

    // TODO-CASE A stream that fails is told with the kind of the failure and never with its text.
    @Test
    void aFailingStreamIsRefused() throws IOException {
        try (InputStream broken = new InputStream() {

            @Override
            public int read() throws IOException {
                throw new IOException("the secret-looking text of the failure");
            }
        }) {
            SecretInputException refused = assertThrows(SecretInputException.class, () -> input(broken).read("p"));
            assertEquals(SecretInputException.Reason.STDIN_FAILED, refused.reason());
            assertEquals("IOException", refused.failureType());
            assertFalse(refused.getMessage().contains("secret-looking"));
            assertFalse(String.valueOf(refused.getCause()).contains("secret-looking"));
        }
    }
}
