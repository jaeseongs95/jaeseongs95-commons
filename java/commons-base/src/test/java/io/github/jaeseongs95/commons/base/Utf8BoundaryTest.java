// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.ChildJvm;

/** The standard streams of a real process: what a fixed program prints is UTF-8 whatever code page the system has. */
class Utf8BoundaryTest {
    @TempDir
    Path temporary;

    private static String strictUtf8(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    /**
     * The child's streams write a code page other than UTF-8 before they are fixed ({@link Utf8BoundaryProbe}). The case therefore shows that the streams are fixed
     * to UTF-8 on every system, rather than passing where the default happens to be UTF-8 already.
     */
    @Test
    void bothStandardStreamsAreUtf8WhateverTheSystemCodePageIs() throws IOException, InterruptedException {
        Path out = temporary.resolve("out");
        Path err = temporary.resolve("err");
        ProcessBuilder builder = new ProcessBuilder(ChildJvm.running(Utf8BoundaryProbe.class, "commons.test").command());
        Process process = builder.redirectOutput(out.toFile()).redirectError(err.toFile()).start();
        assertEquals(0, process.waitFor());
        assertEquals(Utf8BoundaryProbe.TEXT, strictUtf8(Files.readAllBytes(out)));
        assertEquals(Utf8BoundaryProbe.TEXT, strictUtf8(Files.readAllBytes(err)));
    }

    // TODO-CASE Without a terminal a command writes UTF-8, whatever the encoding of the standard stream is.
    @Test
    void withoutATerminalTheOutputIsUtf8() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream standard = new PrintStream(bytes, true, StandardCharsets.UTF_16LE);

        Utf8Boundary.on(standard, null).print("한글 é");

        assertArrayEquals("한글 é".getBytes(StandardCharsets.UTF_8), bytes.toByteArray());
        assertEquals(StandardCharsets.UTF_8, Utf8Boundary.consoleCharset(null));
    }

    // TODO-CASE Bytes that are UTF-8 are read as UTF-8, up to a character they are cut within.
    @Test
    void utf8IsReadAsUtf8UpToACharacterItIsCutWithin() {
        byte[] whole = "완료".getBytes(StandardCharsets.UTF_8);

        assertEquals("done: 완료 é", Utf8Boundary.decode("done: 완료 é".getBytes(StandardCharsets.UTF_8)));
        assertEquals("완", Utf8Boundary.decode(Arrays.copyOf(whole, whole.length - 1)));
    }

    // TODO-CASE Bytes that are no UTF-8 are read in the encoding of the system.
    @Test
    void otherBytesAreReadInTheEncodingOfTheSystem() {
        byte[] korean = {'o', 'k', ' ', (byte) 0xBF, (byte) 0xCF, (byte) 0xB7, (byte) 0xE1};

        assertEquals(new String(korean, Charset.forName(System.getProperty("native.encoding"))), Utf8Boundary.decode(korean));
    }
}
