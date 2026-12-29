// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.io.OutputStream;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The program of a child JVM that only stands there ({@link ChildJvm#running}): it reads its standard input to the end, which comes when the test that started it ends it or
 * closes that input. A test that needs a live process of its own (a host whose start time or process id is read) starts this one.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class WaitingJvm {
    static void main() throws IOException {
        System.in.transferTo(OutputStream.nullOutputStream());
    }
}
