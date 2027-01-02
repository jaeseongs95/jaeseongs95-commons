// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.FaultFileSystem;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** {@link AtomicFiles#write}: protected before its first byte, and what it may take the place of; long names and retries. */
@VeridgerKind("UNIT")
class AtomicFilesWriteTest {
    private static final byte[] BYTES = "content".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path work;

    private PathProtection userAlone() throws IOException {
        return new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(work.resolve("any"), ".write-probe-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
    }

    private List<Path> files() throws IOException {
        try (Stream<Path> entries = Files.list(work)) {
            return entries.toList();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0220")
    void theFileIsProtectedAndNoDraftStays() throws IOException {
        Path target = work.resolve("secret");
        PathProtection protection = userAlone();

        AtomicFiles.write(target, BYTES, protection, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.FORCED, AtomicFiles.Retry.NONE);
        AtomicFiles.write(target, BYTES, protection, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE);

        assertArrayEquals(BYTES, Files.readAllBytes(target));
        assertEquals(List.of(), protection.inspect(target, false));
        assertEquals(List.of(target), files());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0221")
    void theProtectionIsSettledBeforeTheFirstByte() throws IOException {
        Path target = work.resolve("secret");
        List<Long> sizes = new ArrayList<>();
        PathProtection real = userAlone();
        PathProtection refusing = new PathProtection() {
            @Override
            public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
                return real.creation(path, directory);
            }

            @Override
            public List<Exposure> inspect(Path path, boolean directory) throws IOException {
                return real.inspect(path, directory);
            }

            @Override
            public Settlement repair(Path path, boolean directory) throws IOException {
                return real.repair(path, directory);
            }

            @Override
            public Settlement enforce(Path path, boolean directory) throws IOException {
                return real.enforce(path, directory);
            }

            @Override
            public Settlement settleNewKeepingOwner(Path justMade) throws IOException {
                return real.settleNewKeepingOwner(justMade);
            }

            @Override
            public Settlement settleNew(Path justMade) throws IOException {
                sizes.add(Files.size(justMade));
                throw new ExposedPathException(justMade, List.of(new Exposure.EmptyAcl()));
            }
        };

        assertThrows(ExposedPathException.class, () -> AtomicFiles.write(target, BYTES, refusing, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE));

        assertEquals(List.of(0L), sizes);
        assertEquals(List.of(), files());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0222")
    void onlyWhatTheCallerAllowsIsReplaced() throws IOException {
        PathProtection protection = userAlone();
        Path taken = Files.writeString(work.resolve("taken"), "old");
        Path folder = Files.createDirectory(work.resolve("folder"));

        assertThrows(FileAlreadyExistsException.class,
                () -> AtomicFiles.write(taken, BYTES, protection, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE));
        assertEquals("old", Files.readString(taken));
        FileSystemException aFolder = assertThrows(FileSystemException.class,
                () -> AtomicFiles.write(folder, BYTES, protection, AtomicFiles.Existing.ANY_FILE, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE));
        // the reason tells the refusal before anything is written from the failure of the move at the end
        assertEquals("a directory is not replaced", aFolder.getReason());
        Path link = work.resolve("link");
        LinkFixtures.directoryLink(link, folder);
        FileSystemException aLink = assertThrows(FileSystemException.class,
                () -> AtomicFiles.write(link, BYTES, protection, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE));
        assertEquals("not a plain file", aLink.getReason());
        AtomicFiles.write(work.resolve("fresh"), BYTES, protection, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE);
        assertArrayEquals(BYTES, Files.readAllBytes(work.resolve("fresh")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0223")
    void aNameOf250CharactersIsReplaced() throws IOException {
        Path target = Files.writeString(work.resolve("n".repeat(250)), "old");

        AtomicFiles.replace(Files.write(AtomicFiles.createDraft(target), BYTES), target);

        assertArrayEquals(BYTES, Files.readAllBytes(target));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0224")
    void aRetryNeedsSaneDurations() {
        Duration second = Duration.ofSeconds(1);
        assertThrows(IllegalArgumentException.class, () -> new AtomicFiles.Retry(Duration.ZERO, second, second, AtomicFiles.Waiting.SYSTEM));
        assertThrows(IllegalArgumentException.class, () -> new AtomicFiles.Retry(second, Duration.ofMillis(1), second, AtomicFiles.Waiting.SYSTEM));
        assertThrows(IllegalArgumentException.class, () -> new AtomicFiles.Retry(second, second, second.negated(), AtomicFiles.Waiting.SYSTEM));
    }

    private static final AtomicFiles.Retry PATIENT = new AtomicFiles.Retry(Duration.ofMillis(5), Duration.ofMillis(200), Duration.ofHours(1), AtomicFiles.Waiting.SYSTEM);

    /** The file system of the host with one move that the system refuses. */
    private static FaultFileSystem refusingOneMove() {
        return new FaultFileSystem(FileSystems.getDefault()).before(FaultFileSystem.Operation.MOVE, path -> {
            throw new AccessDeniedException(path.toString());
        });
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0225")
    void aRefusedReplacementIsTriedAgain() throws IOException {
        try (FaultFileSystem files = refusingOneMove()) {
            Path target = Files.writeString(work.resolve("target"), "old");
            Path draft = Files.write(work.resolve("draft"), BYTES);

            AtomicFiles.replace(files.wrap(draft), files.wrap(target), PATIENT);

            assertArrayEquals(BYTES, Files.readAllBytes(target));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0226")
    void aRefusalWithoutATargetIsNotTriedAgain() throws IOException {
        try (FaultFileSystem files = refusingOneMove()) {
            Path target = work.resolve("target");
            Path draft = Files.write(work.resolve("draft"), BYTES);

            assertThrows(AccessDeniedException.class, () -> AtomicFiles.replace(files.wrap(draft), files.wrap(target), PATIENT));

            assertTrue(Files.notExists(target));
            assertTrue(Files.notExists(draft));
        }
    }

    /** A clock that only the pauses move, and the time at which each pause began. */
    private static final class FakeWaiting implements AtomicFiles.Waiting {
        private final List<Long> pauses = new ArrayList<>();
        private long nanos;
        private Pause during = () -> {
        };

        @Override
        public long nanoTime() {
            return nanos;
        }

        @Override
        public void pause(Duration duration) throws InterruptedException {
            pauses.add(elapsedMillis());
            nanos += duration.toNanos();
            during.run();
        }

        long elapsedMillis() {
            return Duration.ofNanos(nanos).toMillis();
        }

        AtomicFiles.Retry retry(Duration limit) {
            return new AtomicFiles.Retry(Duration.ofMillis(5), Duration.ofMillis(200), limit, this);
        }
    }

    private interface Pause {
        void run() throws InterruptedException;
    }

    /** A protection that leaves a file as the system made it: what these cases look at is the publication. */
    private static PathProtection asMade() {
        return new PathProtection() {
            @Override
            public FileAttribute<?>[] creation(Path path, boolean directory) {
                return new FileAttribute<?>[0];
            }

            @Override
            public List<Exposure> inspect(Path path, boolean directory) {
                return List.of();
            }

            @Override
            public Settlement repair(Path path, boolean directory) {
                return new Settlement(List.of(), false);
            }

            @Override
            public Settlement enforce(Path path, boolean directory) {
                return new Settlement(List.of(), false);
            }

            @Override
            public Settlement settleNew(Path justMade) {
                return new Settlement(List.of(), false);
            }

            @Override
            public Settlement settleNewKeepingOwner(Path justMade) {
                return new Settlement(List.of(), false);
            }
        };
    }

    /** The file system of the host where every move is refused, however often it is asked. */
    private static FaultFileSystem refusingEveryMove(List<Path> attempts) {
        FaultFileSystem files = new FaultFileSystem(FileSystems.getDefault());
        FaultFileSystem.Meanwhile refuse = new FaultFileSystem.Meanwhile() {
            @Override
            public void on(Path path) throws IOException {
                attempts.add(path);
                files.before(FaultFileSystem.Operation.MOVE, this);
                throw new AccessDeniedException(path.toString());
            }
        };
        return files.before(FaultFileSystem.Operation.MOVE, refuse);
    }

    private static void write(Path target, AtomicFiles.Existing existing, AtomicFiles.Durability durability, AtomicFiles.Retry retry) throws IOException {
        AtomicFiles.write(target, BYTES, asMade(), existing, durability, retry);
    }

    // TODO-CASE A write whose replacement the system refuses for a moment is tried again as the caller says, and once only without a limit.
    @Test
    void aRefusedWriteIsTriedAgainAsTheCallerSays() throws IOException {
        Path target = Files.writeString(work.resolve("target"), "old");

        try (FaultFileSystem refusing = refusingOneMove()) {
            assertThrows(AccessDeniedException.class,
                    () -> write(refusing.wrap(target), AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE));
        }
        assertEquals("old", Files.readString(target));

        FakeWaiting waiting = new FakeWaiting();
        try (FaultFileSystem refusing = refusingOneMove()) {
            write(refusing.wrap(target), AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, waiting.retry(Duration.ofSeconds(2)));
        }

        assertArrayEquals(BYTES, Files.readAllBytes(target));
        assertEquals(List.of(0L), waiting.pauses);
        assertEquals(List.of(target), files());
    }

    // TODO-CASE A refusal that lasts beyond the limit is the failure of the write after growing pauses; the old file stays and no draft is left.
    @Test
    void aWriteRefusedBeyondTheLimitLeavesTheOldFile() throws IOException {
        Path target = Files.writeString(work.resolve("target"), "old");
        List<Path> attempts = new ArrayList<>();
        FakeWaiting waiting = new FakeWaiting();

        try (FaultFileSystem files = refusingEveryMove(attempts)) {
            Path refused = files.wrap(target);
            assertThrows(AccessDeniedException.class,
                    () -> write(refused, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, waiting.retry(Duration.ofMillis(100))));
        }

        assertEquals(List.of(0L, 5L, 15L, 35L, 75L), waiting.pauses);
        assertEquals(100L, waiting.elapsedMillis());
        assertEquals(6, attempts.size());
        assertEquals("old", Files.readString(target));
        assertEquals(List.of(target), files());
    }

    // TODO-CASE An interrupted wait ends the write with the refusal, keeps the interrupt and leaves no draft.
    @Test
    void anInterruptedWaitEndsTheWrite() throws IOException {
        Path target = Files.writeString(work.resolve("target"), "old");
        FakeWaiting waiting = new FakeWaiting();
        waiting.during = () -> {
            throw new InterruptedException("stop");
        };
        boolean interrupted;
        try (FaultFileSystem files = refusingEveryMove(new ArrayList<>())) {
            Path refused = files.wrap(target);
            AccessDeniedException failure = assertThrows(AccessDeniedException.class,
                    () -> write(refused, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, waiting.retry(Duration.ofSeconds(2))));
            assertEquals(List.of("stop"), java.util.Arrays.stream(failure.getSuppressed()).map(Throwable::getMessage).toList());
        } finally {
            interrupted = Thread.interrupted();
        }
        assertTrue(interrupted);
        assertEquals("old", Files.readString(target));
        assertEquals(List.of(target), files());
    }

    // TODO-CASE A write waits for a reader that holds the file open where the system refuses to replace it.
    @Test
    void aReaderThatHoldsTheFileIsWaitedOut() throws IOException {
        Path target = Files.writeString(work.resolve("target"), "old");
        boolean refusedWhileRead = anOpenReaderBlocksReplacement();
        FakeWaiting waiting = new FakeWaiting();
        Closeable held = Files.newInputStream(target);
        waiting.during = () -> {
            if (waiting.pauses.size() == 3) {
                closed(held);
            }
        };
        try {
            write(target, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, waiting.retry(Duration.ofSeconds(2)));
        } finally {
            closed(held);
        }
        assertEquals(refusedWhileRead ? List.of(0L, 5L, 15L) : List.of(), waiting.pauses);
        assertArrayEquals(BYTES, Files.readAllBytes(target));
        assertEquals(List.of(target), files());
    }

    private static void closed(Closeable held) {
        try {
            held.close();
        } catch (IOException failed) {
            throw new java.io.UncheckedIOException(failed);
        }
    }

    private boolean anOpenReaderBlocksReplacement() throws IOException {
        Path probe = Files.createFile(work.resolve("probe"));
        Path other = Files.createFile(work.resolve("probe.other"));
        try (InputStream open = Files.newInputStream(probe)) {
            Files.move(other, probe, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            assertEquals(-1, open.read());
            return false;
        } catch (AccessDeniedException blocked) {
            return true;
        } finally {
            Files.deleteIfExists(other);
            Files.deleteIfExists(probe);
        }
    }

    // TODO-CASE A read that is refused for a moment is tried again and answers; any other failure is thrown at once.
    @Test
    void aRefusedReadIsTriedAgain() throws IOException {
        FakeWaiting waiting = new FakeWaiting();
        List<Integer> tries = new ArrayList<>();

        String read = waiting.retry(Duration.ofSeconds(2)).whileDenied(() -> {
            tries.add(1);
            if (tries.size() <= 2) {
                throw new AccessDeniedException("being replaced");
            }
            return "text";
        });

        assertEquals("text", read);
        assertEquals(List.of(0L, 5L), waiting.pauses);
        assertEquals(15L, waiting.elapsedMillis());
        assertThrows(NoSuchFileException.class, () -> waiting.retry(Duration.ofSeconds(2)).whileDenied(() -> {
            throw new NoSuchFileException("missing");
        }));
        assertEquals(List.of(0L, 5L), waiting.pauses);
    }

    // TODO-CASE A read refused beyond the limit is the failure of the read, and an interrupted wait keeps the interrupt.
    @Test
    void aReadRefusedBeyondTheLimitFails() {
        FakeWaiting waiting = new FakeWaiting();
        List<Integer> tries = new ArrayList<>();
        AtomicFiles.Attempt<String> refused = () -> {
            tries.add(1);
            throw new AccessDeniedException("not ours");
        };

        assertThrows(AccessDeniedException.class, () -> waiting.retry(Duration.ofMillis(100)).whileDenied(refused));

        assertEquals(List.of(0L, 5L, 15L, 35L, 75L), waiting.pauses);
        assertEquals(6, tries.size());

        boolean interrupted;
        try {
            Thread.currentThread().interrupt();
            AtomicFiles.Retry real = new AtomicFiles.Retry(Duration.ofMillis(5), Duration.ofMillis(5), Duration.ofHours(1), AtomicFiles.Waiting.SYSTEM);
            AccessDeniedException failure = assertThrows(AccessDeniedException.class, () -> real.whileDenied(refused));
            assertInstanceOf(InterruptedException.class, failure.getSuppressed()[0]);
        } finally {
            interrupted = Thread.interrupted();
        }
        assertTrue(interrupted);
    }

    // TODO-CASE A publication that fails and cannot remove its draft tells both failures.
    @Test
    void aDraftThatStaysIsToldInTheFailure() {
        FaultFileSystem faults = new FaultFileSystem(FileSystems.getDefault()).failing(FaultFileSystem.Operation.MOVE, _ -> true)
                .failing(FaultFileSystem.Operation.DELETE, path -> path.toString().endsWith(".tmp"));
        Path target = faults.wrap(work.resolve("target"));
        List<Executable> publications = List.of(
                () -> write(target, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE),
                () -> write(target, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE),
                () -> AtomicFiles.replace(AtomicFiles.createDraft(target), target),
                () -> AtomicFiles.createNew(AtomicFiles.createDraft(target), target));

        for (Executable publication : publications) {
            IOException failure = assertThrows(IOException.class, publication);
            assertEquals("simulated MOVE failure", failure.getMessage());
            assertEquals(List.of("simulated DELETE failure"), java.util.Arrays.stream(failure.getSuppressed()).map(Throwable::getMessage).toList());
        }
    }

    // TODO-CASE A forced write forces the folder of the new name once; other writes force no folder, and a name that was taken is not forced.
    @Test
    void aForcedWriteForcesTheFolderOfTheName() throws IOException {
        List<Path> forced = new ArrayList<>();
        Path target = new FaultFileSystem(FileSystems.getDefault()).folderChannels(forced::add).wrap(work.resolve("target"));

        write(target, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.FORCED, AtomicFiles.Retry.NONE);
        assertEquals(List.of(work), forced);
        write(target, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.FORCED, AtomicFiles.Retry.NONE);
        assertEquals(List.of(work, work), forced);
        write(target, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE, AtomicFiles.Retry.NONE);
        assertThrows(FileAlreadyExistsException.class,
                () -> write(target, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.FORCED, AtomicFiles.Retry.NONE));

        assertEquals(List.of(work, work), forced);
    }

    // TODO-CASE A forced write succeeds where the folder is not opened as a channel.
    @Test
    void aFolderThatIsNotOpenedIsNotForced() throws IOException {
        List<Path> forced = new ArrayList<>();
        Path target = new FaultFileSystem(FileSystems.getDefault()).folderChannels(forced::add).failing(FaultFileSystem.Operation.READ, work::equals)
                .wrap(work.resolve("target"));

        write(target, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.FORCED, AtomicFiles.Retry.NONE);

        assertArrayEquals(BYTES, Files.readAllBytes(work.resolve("target")));
        assertEquals(List.of(), forced);
    }

    // TODO-CASE A folder that cannot be forced is the failure of a forced write, with the file under its name.
    @Test
    void aFolderThatCannotBeForcedFailsTheWrite() throws IOException {
        Path target = new FaultFileSystem(FileSystems.getDefault()).folderChannels(_ -> {
            throw new IOException("simulated FORCE failure");
        }).wrap(work.resolve("target"));

        IOException failure = assertThrows(IOException.class,
                () -> write(target, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.FORCED, AtomicFiles.Retry.NONE));

        assertEquals("simulated FORCE failure", failure.getMessage());
        assertArrayEquals(BYTES, Files.readAllBytes(work.resolve("target")));
        assertEquals(List.of(work.resolve("target")), files());
    }
}
