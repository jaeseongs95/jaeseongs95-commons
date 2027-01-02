// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which running program a client takes. */
@VeridgerKind("UNIT")
class ResidentFinderTest {

    private final MemoryBook book = new MemoryBook();
    private final FakeProcesses processes = new FakeProcesses();
    private final TestAddress other = new TestAddress(5555, 11, 7, "another-build", TestAddress.SECRET);

    // TODO-CASE A live program of another build is one to replace for a client that replaces, and the one to use for a client that replaces none.
    @Test
    @DisplayName("a live program of another build is one to replace, or the one to use for a client of any build")
    void aProgramOfAnotherBuild() throws IOException {
        processes.add(11);
        book.address.set(other);

        assertThat(new ResidentFinder<>(book, processes, false).find("mine")).isEqualTo(new ResidentFinder.Lookup.OtherBuild<>(other));
        assertThat(new ResidentFinder<>(book, processes, true).find("mine")).isEqualTo(new ResidentFinder.Lookup.Usable<>(other));
        assertThat(new ResidentFinder<>(book, processes, false).find("another-build")).isEqualTo(new ResidentFinder.Lookup.Usable<>(other));
    }

    // TODO-CASE An address of a process that is gone, and no address, find nothing, and a connection is at an address only while it is the published live one.
    @Test
    @DisplayName("the address of a dead program finds nothing")
    void aDeadProgramIsNothing() throws IOException {
        ResidentFinder<TestAddress> finder = new ResidentFinder<>(book, processes, false);
        assertThat(finder.find("mine")).isEqualTo(new ResidentFinder.Lookup.Nothing<>());
        book.address.set(other);
        assertThat(finder.find("mine")).isEqualTo(new ResidentFinder.Lookup.Nothing<>());
        assertThat(finder.isAt(other)).isFalse();

        processes.add(11);
        assertThat(finder.isAt(other)).isTrue();
        assertThat(finder.isAt(new TestAddress(5556, 11, 7, "another-build", TestAddress.SECRET))).isFalse();
    }
}
