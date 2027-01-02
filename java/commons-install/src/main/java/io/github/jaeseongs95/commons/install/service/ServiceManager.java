// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * The service manager of a host. {@link SystemdServices} and {@link WindowsServices} are the two; the program that uses them picks one by what the host has, such as the
 * wrapper files of its services or {@code systemctl}.
 *
 * <p>A name of a service is made of ASCII letters, digits, {@code _ . @ -}, begins with a letter or digit and has at most 256 characters; every method refuses another name
 * with an {@link IllegalArgumentException}, so a name is never taken for an option of a tool.
 */
public interface ServiceManager {

    /** What a service is doing. */
    enum Phase {
        /** Not installed. */
        ABSENT,
        /** Installed and stopped. */
        INACTIVE,
        /** Starting. */
        ACTIVATING,
        /** At work. */
        ACTIVE,
        /** Ended by a failure and waiting for its restart. */
        AUTO_RESTART,
        /** Ended by a failure. */
        FAILED,
        /** Stopping. */
        DEACTIVATING,
        /** Anything else. */
        UNKNOWN
    }

    /**
     * One look at a service.
     *
     * @param phase what it is doing
     * @param activeState the state in the words of the manager, for a message
     * @param subState the finer state in the words of the manager, for a message
     * @param restartCount how often it was restarted after a failure, 0 where the manager does not tell; a count that grows shows a crash loop
     */
    record State(Phase phase, String activeState, String subState, long restartCount) {

        /**
         * Checks the parts.
         *
         * @throws NullPointerException when a part is {@code null}
         * @throws IllegalArgumentException when the count is negative
         */
        public State {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(activeState, "activeState");
            Objects.requireNonNull(subState, "subState");
            if (restartCount < 0) {
                throw new IllegalArgumentException("restartCount must not be negative");
            }
        }

        /**
         * The state of a service that could not be asked about.
         *
         * @return the state
         */
        public static State unknown() {
            return new State(Phase.UNKNOWN, "unknown", "unknown", 0);
        }
    }

    /** As which account a program is run that works for a service. */
    sealed interface RunAs {

        /** The account of the caller is the one to use: the host has no command that runs a program as the account of a service. */
        record Caller() implements RunAs {
        }

        /**
         * The account of the service.
         *
         * @param name the name of the account
         * @param command what stands before the program and its arguments to run them as that account
         */
        record Account(String name, List<String> command) implements RunAs {

            /**
             * Copies the command.
             *
             * @throws NullPointerException when a part is {@code null}
             */
            public Account {
                Objects.requireNonNull(name, "name");
                command = List.copyOf(command);
            }
        }

        /**
         * The service has an account that cannot be told or used, so nothing is run for it.
         *
         * @param why what is missing
         */
        record Unknown(String why) implements RunAs {

            /**
             * Checks the reason.
             *
             * @throws NullPointerException when {@code why} is {@code null}
             */
            public Unknown {
                Objects.requireNonNull(why, "why");
            }
        }
    }

    /**
     * Asks what a service is doing.
     *
     * @param service its name
     * @return the state
     * @throws IOException when the question fails or takes too long; a {@link ServiceCommandException} tells the answer of the tool
     * @throws InterruptedException when the calling thread is interrupted
     */
    State state(String service) throws IOException, InterruptedException;

    /**
     * Stops services side by side, so that they are down for as long as the slowest of them takes. A service that is not installed or is stopped already is passed over.
     *
     * @param services their names
     * @throws IOException when a service cannot be stopped; the others are stopped all the same
     * @throws InterruptedException when the calling thread is interrupted
     */
    void stop(List<String> services) throws IOException, InterruptedException;

    /**
     * Starts services. One that is {@link #keptOff kept off} is passed over. Services that are held by {@link #holdStarts} do not start before {@link #releaseStarts}.
     *
     * @param services their names
     * @throws IOException when a service cannot be started
     * @throws InterruptedException when the calling thread is interrupted
     */
    void start(List<String> services) throws IOException, InterruptedException;

    /**
     * Keeps services from starting while their files change, until {@link #releaseStarts} or {@link #endHold}. This matters where a stop does not take back a restart that is
     * due (Windows); under systemd a stop does, and nothing happens.
     *
     * @param services their names
     * @throws IOException when a service cannot be held
     * @throws InterruptedException when the calling thread is interrupted
     */
    void holdStarts(List<String> services) throws IOException, InterruptedException;

    /**
     * Lets the held services start again as they did before, without starting them.
     *
     * @throws IOException when a service cannot be released; the others are released all the same
     */
    void releaseStarts() throws IOException;

    /**
     * Forgets the hold once the services have their way of starting from a new registration.
     *
     * @throws IOException when the record of the hold cannot be removed
     */
    void endHold() throws IOException;

    /**
     * Keeps the services that were kept off from starting again, after a new registration let them start.
     *
     * @param services their names
     * @throws IOException when a service cannot be disabled
     * @throws InterruptedException when the calling thread is interrupted
     */
    void keepOff(List<String> services) throws IOException, InterruptedException;

    /**
     * Whether the operator had disabled a service before it was held, so that it is neither started nor waited for.
     *
     * @param service its name
     * @return {@code true} if it stays off
     */
    boolean keptOff(String service);

    /**
     * Tells how to run a program as the account of a service.
     *
     * @param service its name
     * @return how
     * @throws IOException when the definition of the service cannot be read
     */
    RunAs runAs(String service) throws IOException;
}
