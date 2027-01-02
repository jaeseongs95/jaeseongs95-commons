// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;

/**
 * Finds the program that runs for a state folder: the address book names it, and its process must be alive and be the one that published the address (a stale address of a dead
 * program, or of one whose pid is now another process, finds nothing). The caller learns whether what runs is of the build it wants.
 *
 * @param <A> the address
 */
public final class ResidentFinder<A extends ProgramAddress> implements LoopbackProgramClient.Listener<A> {

    private final AddressBook<A> book;
    private final ProcessControl processes;
    private final boolean ofAnyBuild;

    /**
     * A finder.
     *
     * @param book where the address is kept
     * @param processes tells whether the process of an address lives
     * @param ofAnyBuild whether a live program is usable whatever its build (for a client that replaces none)
     */
    public ResidentFinder(AddressBook<A> book, ProcessControl processes, boolean ofAnyBuild) {
        this.book = Objects.requireNonNull(book, "book");
        this.processes = Objects.requireNonNull(processes, "processes");
        this.ofAnyBuild = ofAnyBuild;
    }

    /**
     * What a look at the state folder found.
     *
     * @param <A> the address
     */
    public sealed interface Lookup<A extends ProgramAddress> {

        /**
         * A live program that the client uses.
         *
         * @param <A> the address type
         * @param address its address
         */
        record Usable<A extends ProgramAddress>(A address) implements Lookup<A> {
        }

        /**
         * A live program of another build: it is to be replaced.
         *
         * @param <A> the address type
         * @param address its address
         */
        record OtherBuild<A extends ProgramAddress>(A address) implements Lookup<A> {
        }

        /**
         * No address, or one whose process is gone.
         *
         * @param <A> the address type
         */
        record Nothing<A extends ProgramAddress>() implements Lookup<A> {
        }
    }

    /**
     * The live program, whatever its build.
     *
     * @return its address, or empty
     * @throws IOException when the address cannot be read
     */
    public Optional<A> live() throws IOException {
        Optional<A> read = book.read();
        if (read.isEmpty() || !processes.isLive(read.orElseThrow())) {
            return Optional.empty();
        }
        return read;
    }

    @Override
    public boolean isAt(A address) throws IOException {
        Optional<A> live = live();
        return live.isPresent() && Objects.equals(address, live.orElseThrow());
    }

    /**
     * The live program, told apart by its build.
     *
     * @param wantedBuild the build the client wants
     * @return what there is
     * @throws IOException when the address cannot be read
     */
    public Lookup<A> find(String wantedBuild) throws IOException {
        // Plain branches instead of Optional.map: no lambda in the path of every call.
        Optional<A> found = live();
        if (found.isEmpty()) {
            return new Lookup.Nothing<>();
        }
        A address = found.orElseThrow();
        return ofAnyBuild || Objects.equals(wantedBuild, address.build()) ? new Lookup.Usable<>(address) : new Lookup.OtherBuild<>(address);
    }
}
