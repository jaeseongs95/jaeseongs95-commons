// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

/**
 * Where a running resident program is and how a client proves to it who is calling. The product stores it in a file that belongs to the account alone; an implementation is a value
 * whose {@code equals} compares all of these, and its {@code toString} hides the secret.
 */
public interface ProgramAddress {

    /**
     * The loopback port the program listens at.
     *
     * @return the port
     */
    int port();

    /**
     * The process id of the program.
     *
     * @return the id
     */
    long pid();

    /**
     * When the process started, in epoch milliseconds.
     *
     * @return the start, or 0 where the platform does not tell it
     */
    long processStart();

    /**
     * The build of the program file the process runs ({@link BuildIdentity}).
     *
     * @return the build
     */
    String build();

    /**
     * The password of this start of the program.
     *
     * @return the secret
     */
    String secret();
}
