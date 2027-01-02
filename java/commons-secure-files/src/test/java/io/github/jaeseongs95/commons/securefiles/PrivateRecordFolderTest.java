// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.PathProtection;
import io.github.jaeseongs95.commons.test.LinkFixtures;
import io.github.jaeseongs95.commons.test.SwappedFile;

/** A folder of secret records is used only where every path of it is private, and one holder at a time. */
@VeridgerKind("UNIT")
class PrivateRecordFolderTest {

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final String LOCK = "lock-a";

    @TempDir
    Path root;

    private Path home;
    private Path directory;

    @BeforeEach
    void prepareHome() throws IOException {
        home = Files.createDirectory(root.resolve("home"));
        directory = home.resolve("program").resolve("records");
    }

    private PrivateRecordFolder folder(PathProtection protection) throws IOException {
        return new PrivateRecordFolder(directory, protection, Files.getOwner(home), WellKnownAccounts.host());
    }

    private PrivateRecordFolder plain() throws IOException {
        return folder(new FileProtection.Unprotected());
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private List<String> names() throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.map(entry -> entry.getFileName().toString()).toList();
        }
    }

    private static void refusedLock(PrivateRecordFolder folder, String message) {
        assertThatThrownBy(() -> folder.lock(LOCK, WAIT).close()).isInstanceOf(IOException.class).hasMessageContaining(message);
    }

    // TODO-CASE Records are written, replaced, read with a bound, listed and deleted while the lock is held, and nothing after it is released.
    @Test
    void recordsAreReadAndWrittenUnderTheLock() throws IOException {
        PrivateRecordFolder records = plain();
        PrivateRecordFolder.Locked locked = records.lock(LOCK, WAIT);
        try (locked) {
            assertThat(locked.read("token", 100)).isEmpty();
            locked.write("token", bytes("first"));
            locked.write("token", bytes("second"));
            assertThat(locked.read("token", 6)).hasValue(bytes("second"));
            assertThatThrownBy(() -> locked.read("token", 5)).isInstanceOf(IOException.class).hasMessageContaining("size");
            assertThat(locked.names()).containsExactly(LOCK, "token");
            assertThat(locked.delete("token")).isTrue();
            assertThat(locked.delete("token")).isFalse();
        }
        assertThat(records.directory()).isEqualTo(directory);
        assertThatThrownBy(() -> locked.read("token", 10)).isInstanceOf(IllegalStateException.class);
    }

    // TODO-CASE A folder whose path steps back over a link is refused before anything is created.
    @Test
    void aStepBackOverALinkIsRefused() throws IOException {
        Path link = root.resolve("link");
        LinkFixtures.directoryLinkOrSkip(link, Files.createDirectory(home.resolve("deep")));
        directory = link.resolve("..").resolve("program").resolve("records");

        assertThatThrownBy(() -> plain().lock(LOCK, WAIT).close()).isInstanceOf(IOException.class);
        assertThat(root.resolve("program")).doesNotExist();
        assertThat(home.resolve("program")).doesNotExist();
    }

    // TODO-CASE A volume without permission bits or access lists is refused.
    @Test
    void aVolumeWithoutProtectionIsRefused() throws IOException {
        try (FileSystem zip = FileSystems.newFileSystem(root.resolve("records.zip"), Map.of("create", "true"))) {
            PrivateRecordFolder records = new PrivateRecordFolder(zip.getPath("/home/program/records"), new FileProtection.Unprotected(), Files.getOwner(home),
                    WellKnownAccounts.host());

            refusedLock(records, "unavailable");
        }
    }

    // TODO-CASE A lock file that another made at the same moment is used; one that stays exposed is refused and, when just made, deleted.
    @Test
    void theLockFileIsPrivate() throws IOException {
        Path lockFile = directory.resolve(LOCK);
        PathProtection racing = new ProbeProtection(new FileProtection.Unprotected()) {
            @Override
            public java.nio.file.attribute.FileAttribute<?>[] creation(Path path, boolean folder) throws IOException {
                if (path.equals(lockFile)) {
                    Files.createFile(lockFile);
                }
                return super.creation(path, folder);
            }
        };
        try (PrivateRecordFolder.Locked locked = folder(racing).lock(LOCK, WAIT)) {
            assertThat(locked.names()).containsExactly(LOCK);
        }
        Files.delete(lockFile);

        refusedLock(folder(ProbeProtection.exposedWhenNew(lockFile::equals)), "is not private");
        assertThat(lockFile).doesNotExist();

        refusedLock(folder(ProbeProtection.exposedWhenSeen(lockFile::equals)), "outside the current account");
    }

    // TODO-CASE A record that cannot be made private leaves no draft and no record; a folder in the place of a record and an exposed record are refused.
    @Test
    void aRecordThatIsNotPrivateIsNeverKept() throws IOException {
        Path record = directory.resolve("token");
        try (PrivateRecordFolder.Locked locked = folder(ProbeProtection.exposedWhenNew(path -> path.getFileName().toString().startsWith("..pinned-"))).lock(LOCK, WAIT)) {
            assertThatThrownBy(() -> locked.write("token", bytes("secret"))).isInstanceOf(IOException.class);
            assertThat(names()).containsExactly(LOCK);
        }
        try (PrivateRecordFolder.Locked locked = plain().lock(LOCK, WAIT)) {
            Files.createDirectory(record);
            assertThatThrownBy(() -> locked.write("token", bytes("secret"))).isInstanceOf(IOException.class).hasMessageContaining("not a private regular file");
            assertThatThrownBy(() -> locked.read("token", 10)).isInstanceOf(IOException.class).hasMessageContaining("not a private regular file");
            assertThatThrownBy(() -> locked.delete("token")).isInstanceOf(IOException.class);
            assertThat(names()).containsExactlyInAnyOrder(LOCK, "token");
            Files.delete(record);
        }
        try (PrivateRecordFolder.Locked locked = folder(ProbeProtection.exposedWhenSeen(record::equals)).lock(LOCK, WAIT)) {
            assertThatThrownBy(() -> locked.write("token", bytes("secret"))).isInstanceOf(IOException.class).hasMessageContaining("outside the current account");
            assertThat(names()).containsExactlyInAnyOrder(LOCK, "token");
        }
    }

    // TODO-CASE Another file that takes the path of a new record before it gets the name is never read as the record.
    @Test
    void aSwappedRecordIsNeverStored() {
        SwappedFile.assertNeverInstalled(home, wrapped -> {
            PrivateRecordFolder records = new PrivateRecordFolder(wrapped.resolve("program").resolve("records"), new FileProtection.Unprotected(), Files.getOwner(home),
                    WellKnownAccounts.host());
            try (PrivateRecordFolder.Locked locked = records.lock(LOCK, WAIT)) {
                locked.write("token", bytes("mine"));
                assertThat(locked.read("token", 100)).hasValue(bytes("mine"));
            }
        }, () -> assertThat(directory.resolve("token")).hasContent("mine"), "file changed while it was written");
    }

    // TODO-CASE With access lists an exposed folder of the program, a record folder of another owner and a home that another may change are refused.
    @Test
    void accessListsAboveAndOnTheFolderAreJudged() throws IOException {
        assumeTrue(FileKind.of(root).filter(FileKind.ACL::equals).isPresent(), "needs a file system with access lists");
        UserPrincipal owner = Files.getOwner(home);
        OwnerOnly ownerOnly = new OwnerOnly(AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        ownerOnly.enforce(home, true);
        Path records = Files.createDirectories(directory);
        ownerOnly.enforce(records.getParent(), true);
        ownerOnly.enforce(records, true);

        // the account that owns the folders counts as the system here, so that only the owner of the record folder is wrong for the stranger
        WellKnownAccounts ownerIsSystem = account -> account == WellKnownAccount.SYSTEM ? owner.getName() : "NOBODY\\" + account.name();
        refusedLock(new PrivateRecordFolder(directory, ownerOnly, () -> "PC\\stranger", ownerIsSystem), "not a private folder");

        Path writable = Files.createDirectory(root.resolve("writable-home"));
        ownerOnly.enforce(writable, true);
        var view = Files.getFileAttributeView(writable, java.nio.file.attribute.AclFileAttributeView.class);
        List<AclEntry> entries = new ArrayList<>(view.getAcl());
        entries.add(FilesFixtures.allow(writable.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(WellKnownAccounts.host().nameOf(WellKnownAccount.SERVICE)),
                java.util.Set.of(AclEntryPermission.WRITE_DATA)));
        view.setAcl(entries);
        directory = writable.resolve("program").resolve("records");
        assertThatThrownBy(() -> folder(ownerOnly).lock(LOCK, WAIT).close()).isInstanceOf(ExposedPathException.class);
        assertThat(writable.resolve("program")).doesNotExist();
    }
}
