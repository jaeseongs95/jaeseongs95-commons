// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.securefiles.FileProtection;

/** A program's hold on its state folder and the publication of its address. */
@VeridgerKind("UNIT")
class ResidentPublicationTest {

    private final MemoryBook book = new MemoryBook();

    private java.util.Optional<ResidentPublication<TestAddress>> claim(Path folder) throws IOException {
        return ResidentPublication.claim(folder.resolve("state").resolve("instance.lock"), new FileProtection.Unprotected(), book, book.address::set);
    }

    private static TestAddress own(long pid) {
        return new TestAddress(1, pid, 1, "b", TestAddress.SECRET);
    }

    // TODO-CASE Only one program holds a state folder at a time, and the next one holds it once the first has closed.
    @Test
    @DisplayName("one program holds the folder")
    void oneProgramHoldsTheFolder(@TempDir Path folder) throws IOException {
        try (ResidentPublication<TestAddress> _ = claim(folder).orElseThrow()) {
            assertThat(claim(folder)).isEmpty();
        }
        try (ResidentPublication<TestAddress> next = claim(folder).orElseThrow()) {
            assertThat(next).isNotNull();
        }
    }

    // TODO-CASE Closing withdraws the program's own address, publishes nothing after that, and leaves an address of another process.
    @Test
    @DisplayName("a program withdraws only its own address")
    void aProgramWithdrawsOnlyItsOwnAddress(@TempDir Path folder) throws IOException {
        long pid = ProcessHandle.current().pid();
        try (ResidentPublication<TestAddress> publication = claim(folder).orElseThrow()) {
            assertThat(publication.publish(own(pid))).isTrue();
            assertThat(book.address.get()).isEqualTo(own(pid));
            publication.withdraw();
            assertThat(book.address.get()).isNull();
            assertThat(publication.publish(own(pid))).isFalse();
            assertThat(book.address.get()).isNull();
        }
        try (ResidentPublication<TestAddress> publication = claim(folder).orElseThrow()) {
            publication.publish(own(pid));
            book.address.set(own(pid + 1));
        }
        assertThat(book.address.get()).isEqualTo(own(pid + 1));
    }
}
