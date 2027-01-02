// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.resident.AddressBook;
import io.github.jaeseongs95.commons.resident.ProgramAddress;
import io.github.jaeseongs95.commons.resident.ResidentPublication;
import io.github.jaeseongs95.commons.resident.autostart.AutostartFiles;

/** Claims the single instance of a program, publishes and withdraws its address, and renders its entry at sign-in. */
public final class Main {
    private Main() {
    }

    record Address(long pid, long processStart, int port, String secret, String build) implements ProgramAddress {
    }

    private static final class Book implements AddressBook<Address> {
        private Address address;

        @Override
        public Optional<Address> read() {
            return Optional.ofNullable(address);
        }

        @Override
        public void remove() {
            address = null;
        }
    }

    public static void main(String[] args) throws IOException {
        Path work = Files.createDirectories(Path.of("work")).toRealPath();
        AccessPolicy policy = AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(work.resolve("probe"), "e2e-owner-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS);
        OwnerOnly protection = new OwnerOnly(policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        Path lock = work.resolve("run").resolve("instance.lock");
        Book book = new Book();

        try (ResidentPublication<Address> publication = ResidentPublication.claim(lock, protection, book, address -> book.address = address).orElseThrow()) {
            publication.publish(new Address(ProcessHandle.current().pid(), 0, 1, "secret", "e2e"));
            System.out.println("e2e.resident.published=" + book.read().isPresent());
        }
        System.out.println("e2e.resident.withdrawn=" + book.read().isEmpty());

        String unit = AutostartFiles.systemdUnit("e2e", "e2e program", List.of("/opt/e2e/run"), "start", "stop", Duration.ofSeconds(30));
        System.out.println("e2e.resident.unit=" + unit.lines().anyMatch("KillMode=process"::equals));
    }
}
