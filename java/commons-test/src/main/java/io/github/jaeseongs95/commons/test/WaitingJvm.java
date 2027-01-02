// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.io.OutputStream;

/**
 * The program of a child JVM that only stands there ({@link ChildJvm.Builder#start()}): it reads its standard input to the end, which comes when the test that started it ends it or
 * closes that input. A test that needs a live process of its own (a host whose start time or process id is read) starts this one.
 */
public final class WaitingJvm {
    private WaitingJvm() {
    }
    static void main() throws IOException {
        System.in.transferTo(OutputStream.nullOutputStream());
    }
}
