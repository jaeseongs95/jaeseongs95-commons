// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.CharacterCodingException;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * A secret from the next line of a stream, for a program that runs without a terminal, the way {@code docker login --password-stdin} takes one
 * (<a href="https://docs.docker.com/reference/cli/docker/login/#password-stdin">docker login</a>). One line is read and no further ({@link LineInput#readLine}), so that two
 * secrets can follow each other on one standard input. An empty line is an empty secret; whether that is one is the caller's decision.
 */
public final class StdinSecretInput implements SecretInput {
    private final InputStream stream;
    private final int maxBytes;
    private final LineInput.Bom bom;

    /**
     * An input on a stream.
     *
     * @param stream the stream, which is not closed
     * @param maxBytes the longest secret in bytes, from 0 to {@code Integer.MAX_VALUE - 9}
     * @param bom what is done with a byte order mark at the start of a line
     * @throws IllegalArgumentException when {@code maxBytes} is out of range
     */
    public StdinSecretInput(InputStream stream, int maxBytes, LineInput.Bom bom) {
        this.stream = Objects.requireNonNull(stream, "stream");
        LineInput.requireLimit(maxBytes);
        this.maxBytes = maxBytes;
        this.bom = Objects.requireNonNull(bom, "bom");
    }

    /** {@inheritDoc} The prompt is not shown: nothing is written for a secret that comes from a pipe. */
    @Override
    public char @Nullable [] read(String prompt) {
        byte[] line;
        try {
            line = LineInput.readLine(stream, maxBytes, bom);
        } catch (LineInput.LineTooLongException tooLong) {
            throw new SecretInputException(SecretInputException.Reason.TOO_LONG);
        } catch (IOException failed) {
            throw new SecretInputException(failed);
        }
        if (line == null) {
            return null;
        }
        try {
            return LineInput.utf8(line);
        } catch (CharacterCodingException invalid) {
            throw new SecretInputException(SecretInputException.Reason.NOT_UTF8);
        }
    }
}
