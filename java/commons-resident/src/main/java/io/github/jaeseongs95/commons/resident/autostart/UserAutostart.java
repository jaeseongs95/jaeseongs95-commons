// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

import io.github.jaeseongs95.commons.process.ToolRunner;

/**
 * Registers, asks for and removes the entries that start a program at the sign-in of this user, with the scheduler of the system and without administrator rights. The scheduler is
 * started with a list of words and never through a shell.
 */
public interface UserAutostart {

    /**
     * What one run of the scheduler may take.
     *
     * @param timeout          how long it may run
     * @param grace            the time it is given to end by itself when it is ended
     * @param endWait          how long the end of a killed run and the rest of its output are waited for
     * @param maxOutputBytes   how much of its output is kept for the text of a failure, which says when it was cut
     */
    record Limits(Duration timeout, Duration grace, Duration endWait, int maxOutputBytes) {
        /**
         * Checks the limits.
         *
         * @throws NullPointerException when a duration is null
         * @throws IllegalArgumentException when {@code timeout} or {@code endWait} is not strictly positive, or {@code grace} or {@code maxOutputBytes} is negative
         */
        public Limits {
            Objects.requireNonNull(timeout, "timeout");
            Objects.requireNonNull(grace, "grace");
            Objects.requireNonNull(endWait, "endWait");
            if (!timeout.isPositive() || !endWait.isPositive() || grace.isNegative() || maxOutputBytes < 0) {
                throw new IllegalArgumentException("A run of a scheduler needs a positive timeout and end wait, and a grace and an output limit that are not negative");
            }
        }
    }

    /**
     * The autostart of the scheduler that is there: the first of {@code schtasks.exe}, {@code systemctl} and {@code launchctl} found in the folders. Where none is found, the
     * {@link #kind()} is {@link SchedulerKind#NONE}, nothing is registered and {@link #register} and {@link #remove} are refused.
     *
     * @param searchDirectories where the programs of the schedulers are looked for, in this order; a folder that is not absolute is passed over
     * @param tools             runs the scheduler, such as {@code ToolProcess::run}
     * @param limits            what one run may take
     * @return the autostart
     * @throws NullPointerException when an argument or a folder is null
     */
    static UserAutostart of(List<Path> searchDirectories, ToolRunner tools, Limits limits) {
        return SystemUserAutostart.probe(searchDirectories, tools, limits);
    }

    /**
     * The scheduler of this autostart.
     *
     * @return the scheduler, {@link SchedulerKind#NONE} when none was found
     */
    SchedulerKind kind();

    /**
     * Registers the entry, or replaces the one of that name. systemd reads the entry from the unit file {@code <name>.service} that the caller has written
     * ({@link AutostartFiles#systemdUnit}) and starts it at once; launchd reads the {@link AutostartEntry#definitionFile()} of the entry.
     *
     * @param entry the entry
     * @throws IOException when the scheduler cannot be run, does not end in time or refuses the entry
     * @throws InterruptedException when the calling thread is interrupted
     * @throws UnsupportedOperationException when no scheduler was found
     * @throws IllegalArgumentException when launchd is the scheduler and the entry has no absolute definition file
     */
    void register(AutostartEntry entry) throws IOException, InterruptedException;

    /**
     * Removes the entry of this name.
     *
     * @param name the name of the entry
     * @throws IOException when the scheduler cannot be run, does not end in time or refuses
     * @throws InterruptedException when the calling thread is interrupted
     * @throws UnsupportedOperationException when no scheduler was found
     * @throws IllegalArgumentException when {@code name} is not one of an entry
     */
    void remove(String name) throws IOException, InterruptedException;

    /**
     * Whether an entry of this name is registered.
     *
     * @param name the name of the entry
     * @return {@code true} when the scheduler knows it; {@code false} also where no scheduler was found
     * @throws IOException when the scheduler cannot be run or does not end in time
     * @throws InterruptedException when the calling thread is interrupted
     * @throws IllegalArgumentException when {@code name} is not one of an entry
     */
    boolean isRegistered(String name) throws IOException, InterruptedException;
}
