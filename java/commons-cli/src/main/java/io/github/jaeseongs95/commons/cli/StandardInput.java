// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.InputStream;

import lombok.Getter;

/**
 * The standard input of the process. It is read without a buffer of its own: {@code System.in} would read ahead and take lines that belong to the next command of a script that gives
 * several secrets on one input, so the stream is a {@link FileInputStream} of {@link FileDescriptor#in} and a read takes the bytes asked for and no more. A test plays the input with
 * a subclass or a mock whose {@code stream()} answers a stream of its own.
 */
public class StandardInput {

    /** The input. It is never closed by the program. */
    @Getter
    private final InputStream stream = ofProcess();

    /** The standard input of this process. */
    public StandardInput() {
    }

    /**
     * The standard input of the process, also for the code that runs before the application context exists.
     *
     * @return a stream of it
     */
    public static InputStream ofProcess() {
        return new FileInputStream(FileDescriptor.in);
    }
}
