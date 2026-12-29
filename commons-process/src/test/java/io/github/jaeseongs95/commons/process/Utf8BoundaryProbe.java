// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The process of {@link Utf8BoundaryTest}: its standard streams write a code page other than UTF-8 (Korean Windows's, whatever this machine's is) until they are fixed, and it then
 * prints one text through each.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Utf8BoundaryProbe {
    static final String TEXT = "표준 한글";
    private static final Charset CODE_PAGE = Charset.forName("MS949");

    static void main() {
        System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out), true, CODE_PAGE));
        System.setErr(new PrintStream(new FileOutputStream(FileDescriptor.err), true, CODE_PAGE));
        Utf8Boundary.fixStandardStreams();
        System.out.print(TEXT);
        System.err.print(TEXT);
        System.out.flush();
        System.err.flush();
    }
}
