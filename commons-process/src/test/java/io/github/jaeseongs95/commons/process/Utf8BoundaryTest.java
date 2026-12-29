// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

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
}
