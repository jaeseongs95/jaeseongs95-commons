// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

/** An address of a program of a test. */
record TestAddress(int port, long pid, long processStart, String build) implements ProgramAddress {

    static final String SECRET = "test-secret";

    @Override
    public String secret() {
        return SECRET;
    }
}
