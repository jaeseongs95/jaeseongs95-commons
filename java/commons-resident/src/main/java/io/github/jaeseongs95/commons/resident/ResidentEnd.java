// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import io.github.jaeseongs95.commons.base.TimeBudget;

/** Waits for a program to end, and ends one that does not end by itself. */
final class ResidentEnd {

    /** How a wait for the end of a program ended. */
    enum GoneWait {
        /** The program is gone. */
        GONE,
        /** The program is still alive after the whole wait of its own length: it does not end by itself. */
        WAITED_IN_FULL,
        /** The program is still alive when the budget cut the wait short: it may still be ending, and the time is out. */
        OUT_OF_TIME
    }

    private final String program;
    private final ProcessControl processes;
    private final long goneWaitMillis;
    private final long pollMillis;
    private final Ticker ticker;

    ResidentEnd(String program, ProcessControl processes, long goneWaitMillis, long pollMillis, Ticker ticker) {
        this.program = program;
        this.processes = processes;
        this.goneWaitMillis = goneWaitMillis;
        this.pollMillis = pollMillis;
        this.ticker = ticker;
    }

    /** Waits until the program is gone, no longer than the wait for an end and the limit; says which of the two ended the wait. */
    GoneWait await(ProgramAddress address, TimeBudget limit) throws ResidentException {
        TimeBudget.Wait wait = limit.waitUpTo(goneWaitMillis);
        long end = ticker.nanoTime() + wait.millis() * 1_000_000L;
        while (processes.isLive(address)) {
            if (ticker.nanoTime() - end >= 0) {
                return wait.cutByBudget() ? GoneWait.OUT_OF_TIME : GoneWait.WAITED_IN_FULL;
            }
            pause();
        }
        return GoneWait.GONE;
    }

    /** One pause between two looks at what is waited for. */
    void pause() throws ResidentException {
        try {
            ticker.sleep(pollMillis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResidentException("the client was interrupted while waiting for " + program, interrupted);
        }
    }
}
