// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.time.Instant;
import java.util.Optional;

import io.github.jaeseongs95.commons.process.ProcessIdentity;

/**
 * Whether the process that an address names is still the one that published it, and the way to end it. A pid alone is not enough, as it is given again after a process ends, so the
 * address holds the start time too, and a process of another account is a stranger ({@link ProcessIdentity#running}).
 */
public interface ProcessControl {

    /**
     * Whether the process of this address is alive and is the one the address names.
     *
     * @param address the address
     * @return whether it runs
     */
    boolean isLive(ProgramAddress address);

    /**
     * Ends the process of this address if it is the one that runs; a stranger is left alone.
     *
     * @param address the address
     */
    void destroy(ProgramAddress address);

    /**
     * The processes of this host.
     *
     * @return the control of them
     */
    static ProcessControl system() {
        return new SystemProcesses();
    }

    /**
     * The start time of this process, as an address holds it.
     *
     * @return epoch milliseconds, or 0 where the platform does not tell it
     */
    static long startOfCurrent() {
        Optional<Instant> start = ProcessHandle.current().info().startInstant();
        return start.isPresent() ? start.orElseThrow().toEpochMilli() : 0L;
    }
}
