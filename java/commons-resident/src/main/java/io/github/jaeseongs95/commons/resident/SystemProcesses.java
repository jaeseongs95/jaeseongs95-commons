// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.process.ProcessIdentity;

/** The processes of this host as a {@link ProcessControl}. */
final class SystemProcesses implements ProcessControl {

    @Override
    public boolean isLive(ProgramAddress address) {
        return running(address).isPresent();
    }

    @Override
    public void destroy(ProgramAddress address) {
        Optional<ProcessHandle> process = running(address);
        if (process.isPresent()) {
            process.orElseThrow().destroyForcibly();
        }
    }

    private static Optional<ProcessHandle> running(ProgramAddress address) {
        // a start of 0 is the epoch, which matches only a process whose start is unknown too and whose account is confirmed
        return new ProcessIdentity(address.pid(), Instant.ofEpochMilli(address.processStart())).running(ProcessAccount.name().orElse(null), Duration.ZERO);
    }
}
