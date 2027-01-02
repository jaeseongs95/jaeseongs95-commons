// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.segmentstore;

import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.BUSY;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.CORRUPTED;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.IO;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.UNSAFE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.crypto.SegmentCipher;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.test.FaultFileSystem;
import io.github.jaeseongs95.commons.test.FaultFileSystem.Operation;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** What cannot be read is a failure of the storage, never "nothing is there"; a linked folder is never followed; a name is never taken over. */
@VeridgerKind("UNIT")
class SegmentStoreFaultTest {

    private static final byte[] FIRST = "the first content".getBytes(StandardCharsets.UTF_8);
    private static final byte[] SECOND = "the second content".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path work;

    private Path root;
    private SegmentStore store;
    private final SecretKey key = Stores.key(0);
    private final SegmentStore.Blob blob = Stores.blob("aa00000000000000000000000000000a");
    private final SegmentStore.Blob other = Stores.blob("bb00000000000000000000000000000b");

    @BeforeEach
    void open() throws IOException {
        root = work.resolve("store");
        store = Stores.store(work, root);
        store.prepare();
    }

    private Path file() {
        return Stores.fileOf(root, blob);
    }

    /** The same folder seen through {@code faults}. */
    private SegmentStore through(FaultFileSystem faults) throws IOException {
        return Stores.store(work, faults.wrap(root));
    }

    private static FaultFileSystem faults() {
        return new FaultFileSystem(FileSystems.getDefault());
    }

    // TODO-CASE A stored file that cannot be looked at is a failure of the storage for every call, not a missing or a damaged file.
    @Test
    void anUnreadableFileIsNotAMissingOne() throws IOException {
        Stores.write(store, blob, key, FIRST);
        try (FaultFileSystem faults = faults().failing(Operation.READ_ATTRIBUTES, file()::equals)) {
            SegmentStore failing = through(faults);
            Stores.assertFails(IO, () -> failing.read(blob, key, 0, 10));
            Stores.assertFails(IO, () -> failing.verify(blob, key));
            Stores.assertFails(IO, () -> failing.stream(blob, key, OutputStream.nullOutputStream()));
            Stores.assertFails(IO, () -> failing.rekey(blob, key, other, key));
            Stores.assertFails(IO, () -> failing.exists(blob));
            Stores.assertFails(IO, () -> failing.remove(blob));
            Stores.assertFails(IO, () -> failing.quarantine(blob));
            Stores.assertFails(IO, () -> failing.append(blob, key, 1, 1, SECOND, Stores.sha(SECOND)));
            Stores.assertFails(IO, () -> failing.finish(blob, key, 1, 1, 1, Stores.sha(FIRST)));
        }
        assertThat(store.verify(blob, key).sizeBytes()).isEqualTo(FIRST.length);
    }

    // TODO-CASE A failing open is a storage failure, and a rekey that fails removes its new file or keeps the failure to remove it.
    @Test
    void aFailingDiskIsAStorageFailure() throws IOException {
        Stores.write(store, blob, key, FIRST);
        try (FaultFileSystem faults = faults().failing(Operation.READ, file()::equals)) {
            SegmentStore unreadable = through(faults);
            Stores.assertFails(IO, () -> unreadable.stream(blob, key, new ByteArrayOutputStream()));
            Stores.assertFails(IO, () -> unreadable.read(blob, key, 0, 10));
            Stores.assertFails(IO, () -> unreadable.verify(blob, key));
            Stores.assertFails(IO, () -> unreadable.rekey(blob, key, other, key));
        }
        assertThat(store.exists(other)).isFalse();

        try (FaultFileSystem faults = faults().failing(Operation.READ, file()::equals).failing(Operation.DELETE, path -> path.equals(Stores.fileOf(root, other)))) {
            SegmentStore stuck = through(faults);
            assertThat(Stores.failureOf(IO, () -> stuck.rekey(blob, key, other, key)).getSuppressed()).isNotEmpty();
        }

        try (FaultFileSystem faults = faults().failing(Operation.WRITE, path -> path.startsWith(root))) {
            SegmentStore unwritable = through(faults);
            SegmentStore.Blob fresh = Stores.blob("cc00000000000000000000000000000c");
            Stores.assertFails(IO, () -> unwritable.append(fresh, key, 0, 0, FIRST, Stores.sha(FIRST)));
            Stores.assertFails(IO, () -> unwritable.finish(fresh, key, 0, 0, 0, Stores.sha(new byte[0])));
        }
    }

    // TODO-CASE A folder or a file that cannot be looked at ends a list with a failure instead of being left out.
    @Test
    void anUnreadableEntryIsNotLeftOut() throws IOException {
        Stores.write(store, blob, key, FIRST);
        for (Path unreadable : new Path[] {file(), file().getParent()}) {
            try (FaultFileSystem faults = faults().failing(Operation.READ_ATTRIBUTES, unreadable::equals)) {
                Stores.assertFails(IO, through(faults)::list);
            }
        }
        for (Path unreadable : new Path[] {root, root.resolve(Stores.QUARANTINE)}) {
            try (FaultFileSystem faults = faults().failing(Operation.READ_ATTRIBUTES, unreadable::equals)) {
                Stores.assertFails(IO, through(faults)::listQuarantined);
            }
        }
        assertThat(store.list()).extracting(SegmentStore.StoredFile::name).containsExactly(blob.name());
    }

    // TODO-CASE A file is not moved to a name that cannot be looked at or that appears between the look and the move.
    @Test
    void aNameIsNeverTakenOver() throws IOException {
        store.append(blob, key, 0, 0, FIRST, Stores.sha(FIRST));
        store.quarantine(blob);
        try (FaultFileSystem racing = faults().failing(Operation.MOVE, _ -> {
            try {
                Files.write(file(), SECOND);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            return false;
        })) {
            SegmentStore raced = through(racing);

            assertThat(Stores.failureOf(IO, () -> raced.restore(blob)).getCause()).isInstanceOf(FileAlreadyExistsException.class);
        }
        assertThat(file()).hasBinaryContent(SECOND);

        try (FaultFileSystem faults = faults().failing(Operation.READ_ATTRIBUTES, file()::equals)) {
            SegmentStore blind = through(faults);
            Stores.assertFails(IO, () -> blind.restore(blob));
            Stores.assertFails(IO, () -> blind.quarantine(blob));
        }
        assertThat(file()).hasBinaryContent(SECOND);
        assertThat(store.listQuarantined()).hasSize(1);
    }

    // TODO-CASE A folder of the store or a quarantine that is a link or a junction is never listed, emptied or written through.
    @Test
    void aLinkedFolderIsNeverFollowed() throws IOException {
        Path outside = Files.createDirectories(work.resolve("outside"));
        Path victim = Files.write(outside.resolve(blob.name()), FIRST);
        Path shard = root.resolve(blob.folder());
        LinkFixtures.directoryLinkOrSkip(shard, outside);

        assertThat(store.list()).isEmpty();
        Stores.assertFails(UNSAFE, () -> store.exists(blob));
        Stores.assertFails(UNSAFE, () -> store.remove(blob));
        Stores.assertFails(UNSAFE, () -> store.quarantine(blob));
        Stores.assertFails(UNSAFE, () -> store.append(blob, key, 0, 0, SECOND, Stores.sha(SECOND)));
        Stores.assertFails(UNSAFE, () -> store.read(blob, key, 0, 10));
        assertThat(victim).hasBinaryContent(FIRST);

        Files.delete(shard);
        Path quarantine = root.resolve(Stores.QUARANTINE);
        Files.delete(quarantine);
        LinkFixtures.directoryLinkOrSkip(quarantine, outside);
        Stores.assertFails(UNSAFE, store::listQuarantined);
        Stores.assertFails(UNSAFE, () -> store.purge(_ -> true));
        assertThat(victim).exists();
        store.append(other, key, 0, 0, SECOND, Stores.sha(SECOND));
        Stores.assertFails(UNSAFE, () -> store.quarantine(other));
        assertThat(outside.resolve(other.name())).doesNotExist();
        assertThat(Stores.fileOf(root, other)).exists();
        Files.delete(quarantine);
    }

    // TODO-CASE A finish looks at the end of a closed file again inside the lock and does not answer for a file that changed meanwhile.
    @Test
    void aFinishLooksAgainInsideTheLock() throws IOException {
        byte[] sha = Stores.sha(FIRST);
        Stores.write(store, blob, key, FIRST);
        long stored = Files.size(file()) - SegmentCipher.OVERHEAD;
        AtomicInteger looks = new AtomicInteger();
        try (FaultFileSystem faults = faults().failing(Operation.READ, path -> {
            if (path.equals(file()) && looks.incrementAndGet() == 2) {
                try {
                    Stores.leaveTail(file(), stored, new byte[SegmentCipher.OVERHEAD]);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            }
            return false;
        })) {
            SegmentStore raced = through(faults);

            Stores.assertFails(CORRUPTED, () -> raced.finish(blob, key, stored, 1, FIRST.length, sha));
        }
        assertThat(looks).hasValue(2);
    }

    // TODO-CASE A finish whose file another finish closed between its look and its open is told to come again.
    @Test
    void aFinishThatFindsTheFileClosedAtItsOpenIsBusy() throws IOException {
        Path probe = Files.createFile(work.resolve("probe"));
        FileModes.makeReadOnly(probe);
        boolean writable = Files.isWritable(probe);
        FileModes.makeWritable(probe);
        assumeFalse(writable, "this process may write a read-only file");
        byte[] sha = Stores.sha(FIRST);
        long stored = store.append(blob, key, 0, 0, FIRST, sha);
        try (FaultFileSystem faults = faults().before(Operation.WRITE, _ -> store.finish(blob, key, stored, 1, FIRST.length, sha))) {
            SegmentStore raced = through(faults);

            Stores.assertFails(BUSY, () -> raced.finish(blob, key, stored, 1, FIRST.length, sha));
        }
        assertThat(store.verify(blob, key).sizeBytes()).isEqualTo(FIRST.length);
    }
}
