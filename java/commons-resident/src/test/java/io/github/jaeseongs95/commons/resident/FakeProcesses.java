// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Processes of a test: the live ones are those the test names; a stubborn one survives being destroyed. */
final class FakeProcesses implements ProcessControl {

    final Set<Long> live = new HashSet<>();
    final Set<Long> stubborn = new HashSet<>();
    final List<Long> destroyed = new ArrayList<>();

    @Override
    public synchronized boolean isLive(ProgramAddress address) {
        return live.contains(address.pid());
    }

    @Override
    public synchronized void destroy(ProgramAddress address) {
        destroyed.add(address.pid());
        if (!stubborn.contains(address.pid())) {
            live.remove(address.pid());
        }
    }

    synchronized void add(long pid) {
        live.add(pid);
    }

    synchronized void end(long pid) {
        live.remove(pid);
    }
}
