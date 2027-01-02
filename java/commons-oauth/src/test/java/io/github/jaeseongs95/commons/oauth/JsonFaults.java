// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.Serial;
import java.util.Arrays;

import io.github.jaeseongs95.commons.files.FileLocks;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Failures of a test: a mapper that cannot write, and whether a thread waits for a file lock. */
final class JsonFaults {

    private JsonFaults() {
    }

    static JacksonException sample() {
        try {
            JsonMapper.builder().build().readValue("{", Object.class);
        } catch (JacksonException expected) {
            return expected;
        }
        throw new AssertionError("expected malformed JSON to throw JacksonException");
    }

    /** A mapper whose write number {@code failing}, counted from 1, throws {@code failure}; every other write is real. */
    static JsonMapper failingWrite(int failing, JacksonException failure) {
        return new JsonMapper() {
            @Serial
            private static final long serialVersionUID = 1L;
            private int calls;

            @Override
            public byte[] writeValueAsBytes(Object value) {
                calls++;
                if (calls == failing) {
                    throw failure;
                }
                return super.writeValueAsBytes(value);
            }
        };
    }

    static boolean waitsForAFileLock(Thread thread) {
        return Arrays.stream(thread.getStackTrace()).anyMatch(frame -> frame.getClassName().startsWith(FileLocks.class.getName()));
    }
}
