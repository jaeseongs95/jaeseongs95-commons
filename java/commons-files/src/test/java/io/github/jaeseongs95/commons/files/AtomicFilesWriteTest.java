// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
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

        AtomicFiles.write(target, BYTES, protection, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.FORCED);
        AtomicFiles.write(target, BYTES, protection, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE);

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

        assertThrows(ExposedPathException.class, () -> AtomicFiles.write(target, BYTES, refusing, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.NONE));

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
                () -> AtomicFiles.write(taken, BYTES, protection, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.NONE));
        assertEquals("old", Files.readString(taken));
        assertThrows(FileSystemException.class, () -> AtomicFiles.write(folder, BYTES, protection, AtomicFiles.Existing.ANY_FILE, AtomicFiles.Durability.NONE));
        Path link = work.resolve("link");
        LinkFixtures.directoryLink(link, folder);
        assertThrows(FileSystemException.class, () -> AtomicFiles.write(link, BYTES, protection, AtomicFiles.Existing.PLAIN_FILE, AtomicFiles.Durability.NONE));
        AtomicFiles.write(work.resolve("fresh"), BYTES, protection, AtomicFiles.Existing.NOTHING, AtomicFiles.Durability.NONE);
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
        assertThrows(IllegalArgumentException.class, () -> new AtomicFiles.Retry(Duration.ZERO, second, second));
        assertThrows(IllegalArgumentException.class, () -> new AtomicFiles.Retry(second, Duration.ofMillis(1), second));
        assertThrows(IllegalArgumentException.class, () -> new AtomicFiles.Retry(second, second, second.negated()));
    }

    private static final AtomicFiles.Retry PATIENT = new AtomicFiles.Retry(Duration.ofMillis(5), Duration.ofMillis(200), Duration.ofHours(1));

    /** The file system of the host with one move that the system refuses. */
    private static FaultFileSystem refusingOneMove() {
        return new FaultFileSystem(FileSystems.getDefault()).before(FaultFileSystem.Operation.MOVE, path -> {
            throw new AccessDeniedException(path.toString());
        });
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0225")
    void aRefusedReplacementIsTriedAgain() throws IOException {
        FaultFileSystem files = refusingOneMove();
        Path target = Files.writeString(work.resolve("target"), "old");
        Path draft = Files.write(work.resolve("draft"), BYTES);

        AtomicFiles.replace(files.wrap(draft), files.wrap(target), PATIENT);

        assertArrayEquals(BYTES, Files.readAllBytes(target));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0226")
    void aRefusalWithoutATargetIsNotTriedAgain() throws IOException {
        FaultFileSystem files = refusingOneMove();
        Path target = work.resolve("target");
        Path draft = Files.write(work.resolve("draft"), BYTES);

        assertThrows(AccessDeniedException.class, () -> AtomicFiles.replace(files.wrap(draft), files.wrap(target), PATIENT));

        assertTrue(Files.notExists(target));
        assertTrue(Files.notExists(draft));
    }
}
