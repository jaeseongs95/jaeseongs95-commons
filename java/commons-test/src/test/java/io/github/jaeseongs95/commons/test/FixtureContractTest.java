// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.TestAbortedException;

import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.crypto.LocalPrivateStorage;
import io.github.jaeseongs95.commons.crypto.SecretStorageException;
import io.github.jaeseongs95.commons.crypto.SecretStorageFailure;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The promises of the small fixtures other tests stand on: names, access given and taken away, the storage stand-in and the child processes. */
@Timeout(120)
@VeridgerKind("UNIT")
class FixtureContractTest {
    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-UNIT-0788")
    void aRelativePathIsJoinedWithSlashesAndARootedOneIsRefused() {
        assertEquals("a/b/c", PathNames.slashed(Path.of("a", "b", "c")));
        assertEquals("a", PathNames.slashed(Path.of("a")));
        assertEquals("", PathNames.slashed(Path.of("")));
        assertThrows(IllegalArgumentException.class, () -> PathNames.slashed(work.toAbsolutePath()));
        assertThrows(IllegalArgumentException.class, () -> PathNames.slashed(work.toAbsolutePath().getRoot().resolve("a")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0789")
    void aBackslashThatDoesNotSeparateNamesStaysALetterOfTheName() {
        Assumptions.assumeFalse(FileSystemFeatures.backslashSeparates(), "a backslash separates names on this file system");

        assertEquals("a\\b/c", PathNames.slashed(Path.of("a\\b", "c")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0790")
    void aNameTheJvmCannotMakeEndsTheTestAsAnAssumptionThatNamesIt() {
        MakeableNames.assumeMakeable("plain.txt");

        TestAbortedException aborted = assertThrows(TestAbortedException.class, () -> MakeableNames.assumeMakeable("nul\u0000name"));

        assertTrue(aborted.getMessage().contains("cannot make a file name"), aborted.getMessage());
        assertThrows(InvalidPathException.class, () -> Path.of("nul\u0000name"), "control: the JDK refuses the name");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0791")
    void aFileWhoseReadRightIsTakenCannotBeReadUntilTheDenialIsClosed() throws Exception {
        Path file = Files.writeString(work.resolve("denied.txt"), "text");

        try (AccessDenials.Denial _ = AccessDenials.denyRead(file)) {
            assertThrows(AccessDeniedException.class, () -> Files.readString(file));
        }

        assertEquals("text", Files.readString(file), "the right is given back");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0792")
    void aFolderWhoseListingRightIsTakenCannotBeListedUntilTheDenialIsClosed() throws Exception {
        Path folder = Files.createDirectory(work.resolve("denied"));
        assertTrue(AccessDenials.listable(folder));

        try (AccessDenials.Denial _ = AccessDenials.denyListing(folder)) {
            assertFalse(AccessDenials.listable(folder));
        }

        assertTrue(AccessDenials.listable(folder), "the right is given back");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0793")
    void onlyAPathGivenToAnotherAccountIsOpenToOthers() throws Exception {
        Path file = work.resolve("private.txt");
        new LocalPrivateStorage(new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(file, ".probe-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING), LocalPrivateStorage.ReadCheck.NONE, 1024, PinnedDirectory::fileKey).writeSecret(file, new byte[] {1}, AtomicFiles.Existing.NOTHING);
        assertFalse(ForeignAccess.isOpenToOthers(file), "control: a file made private to its owner");

        ForeignAccess.grantRead(file);

        assertTrue(ForeignAccess.isOpenToOthers(file));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0794")
    void theStorageStandInKeepsTheContractOfTheStorageAndRecordsTheCalls() throws Exception {
        TestPrivateStorage storage = new TestPrivateStorage();
        Path folder = work.resolve("a").resolve("b");
        Path file = folder.resolve("secret");

        storage.createFolder(folder);
        storage.writeSecret(file, new byte[] {1}, AtomicFiles.Existing.NOTHING);
        assertThrows(FileAlreadyExistsException.class, () -> storage.writeSecret(file, new byte[] {2}, AtomicFiles.Existing.NOTHING));
        Files.write(file, new byte[0]);
        SecretStorageException empty = assertThrows(SecretStorageException.class, () -> storage.readSecret(file));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EMPTY, empty.failure());
        assertEquals(file.toString(), empty.path());

        Files.writeString(file, "value");
        SecretValue secret = storage.readSecret(file);
        assertArrayEquals("value".getBytes(StandardCharsets.UTF_8), secret.revealBytes(), "the value keeps its bytes after the stand-in cleared its own copy");
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, assertThrows(SecretStorageException.class, () -> storage.readSecret(folder)).failure());
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, assertThrows(SecretStorageException.class, () -> storage.requireSafeFolder(file)).failure());
        assertThrows(NoSuchFileException.class, () -> storage.readSecret(folder.resolve("missing")));

        try (var entries = Files.list(folder)) {
            assertEquals(List.of(file), entries.toList(), "no draft is left");
        }

        List<String> calls = storage.calls();
        assertEquals(List.of("createFolder " + folder, "writeSecret " + file, "writeSecret " + file, "readSecret " + file), calls.subList(0, 4));
        assertEquals("readSecret " + folder.resolve("missing"), calls.getLast());
        assertThrows(UnsupportedOperationException.class, () -> calls.add("x"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0795")
    void accessDenialClosesOnCheckFailureAndChainsSuppressedCleanupErrors() {
        AtomicBoolean closedOnAbort = new AtomicBoolean();
        assertThrows(TestAbortedException.class, () -> AccessDenials.verifyDenied(() -> closedOnAbort.set(true), () -> true, "still readable"));
        assertTrue(closedOnAbort.get(), "denial must be closed when check aborts");

        IOException primary = new IOException("check boom");
        IOException cleanup = new IOException("close boom");
        IOException thrown = assertThrows(IOException.class, () -> AccessDenials.verifyDenied(() -> {
            throw cleanup;
        }, () -> {
            throw primary;
        }, "ignored"));
        assertEquals(primary, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertEquals(cleanup, thrown.getSuppressed()[0]);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0796")
    void theJavaLauncherIsToldByTheFileNameOfItsCommand() {
        Path bin = work.resolve("bin");
        assertTrue(ChildJvm.isJavaProgramName(bin.resolve("java").toString()));
        assertTrue(ChildJvm.isJavaProgramName(bin.resolve("java.exe").toString()));
        assertTrue(ChildJvm.isJavaProgramName(bin.resolve("javaw").toString()));
        assertTrue(ChildJvm.isJavaProgramName(bin.resolve("JAVAW.EXE").toString()));
        assertFalse(ChildJvm.isJavaProgramName(bin.resolve("javac").toString()));
        assertFalse(ChildJvm.isJavaProgramName(bin.resolve("javadoc").toString()));
        assertFalse(ChildJvm.isJavaProgramName(bin.resolve("javascript").toString()));
        assertFalse(ChildJvm.isJavaProgramName(bin.resolve("java.sh").toString()));
        assertFalse(ChildJvm.isJavaProgramName(bin.resolve("python").toString()));
        assertFalse(ChildJvm.isJavaProgramName(work.resolve("java").resolve("git").toString()), "a folder named java is not the program");
        assertFalse(ChildJvm.isJavaProgramName(""));
        assertFalse(ChildJvm.isJavaProgramName(work.toAbsolutePath().getRoot().toString()), "a root has no file name");
        assertTrue(ChildJvm.isJava(ProcessHandle.current()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0797")
    void theClassPathOfTheChildIsTheOneGiven() throws Exception {
        ChildJvm.Result result = ChildJvm.running(WaitingJvm.class).classpath(work.toString()).run();

        assertNotEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains(WaitingJvm.class.getName()), "the main class is not on the given class path: " + result.output());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0798")
    void theWaitingChildStandsUntilItsInputIsClosedAndThenEndsWell() throws Exception {
        Process child = ChildJvm.running(WaitingJvm.class).workingDirectory(work).start();
        try {
            try (OutputStream input = child.getOutputStream()) {
                input.write("still here\n".getBytes(StandardCharsets.UTF_8));
                input.flush();
                assertTrue(child.isAlive(), "a child that has input left to wait for stands");
            }
            assertTrue(child.waitFor(1, TimeUnit.MINUTES), "the end of its input ends it");
            assertEquals(0, child.exitValue());
        } finally {
            child.destroyForcibly();
        }
    }
}
