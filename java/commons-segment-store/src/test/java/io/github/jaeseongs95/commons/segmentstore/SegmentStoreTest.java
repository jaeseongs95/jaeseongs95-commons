// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.segmentstore;

import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.BUSY;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.CHUNK_CONFLICT;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.CHUNK_MISSING;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.CORRUPTED;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.FULL;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.HASH_MISMATCH;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.IO;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.SHORT;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.SIZE_MISMATCH;
import static io.github.jaeseongs95.commons.segmentstore.SegmentStoreException.Reason.UNSAFE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.crypto.SegmentCipher;
import io.github.jaeseongs95.commons.files.FileModes;

/** Appending, finishing, reading, rekeying and moving the files of a store, and what a damaged file or a failing disk is told as. */
@VeridgerKind("UNIT")
class SegmentStoreTest {

    private static final byte[] CHUNK = "chunk-data".getBytes(StandardCharsets.UTF_8);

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

    private byte[] threeChunks(SegmentStore.Blob into) {
        return Stores.write(store, into, key, Stores.body(100, 1), Stores.body(200, 2), Stores.body(50, 3));
    }

    private void assertCorrupted() {
        Stores.assertFails(CORRUPTED, () -> store.read(blob, key, 0, Stores.MOST));
        Stores.assertFails(CORRUPTED, () -> store.verify(blob, key));
    }

    // TODO-CASE One changed byte of a ciphertext, a tag, an IV or a length, swapped segments, a cut tail, a removed end mark and the file of another blob are damage.
    @Test
    void aDamagedFileIsNeverRead() throws IOException {
        byte[] plain = threeChunks(blob);
        byte[] raw = Files.readAllBytes(file());
        List<byte[]> segments = Stores.segments(raw);
        assertThat(segments).as("three chunks and the end mark").hasSize(4);
        assertThat(store.read(blob, key, 0, Stores.MOST).data()).isEqualTo(plain);

        int second = segments.getFirst().length;
        int[] changed = {second + SegmentCipher.LENGTH_BYTES + SegmentCipher.IV_BYTES + 5, second + SegmentCipher.LENGTH_BYTES + 3, second + SegmentCipher.LENGTH_BYTES - 1,
                raw.length - 1, 0};
        for (int index : changed) {
            byte[] damaged = raw.clone();
            damaged[index] ^= 1;
            Stores.replace(file(), damaged);
            assertCorrupted();
        }
        byte[] one = segments.get(0);
        byte[] two = segments.get(1);
        byte[] three = segments.get(2);
        byte[] mark = segments.get(3);
        for (byte[] damaged : List.of(Stores.joined(two, one, three, mark), Stores.joined(one, two, three), Stores.joined(one, two), Arrays.copyOf(raw, raw.length - 10),
                Arrays.copyOf(raw, 2), new byte[0])) {
            Stores.replace(file(), damaged);
            assertCorrupted();
        }
        Stores.replace(file(), Stores.joined(one, two, three));
        Stores.assertFails(CORRUPTED, () -> store.read(blob, key, 0, 10));
        Stores.assertFails(CORRUPTED, () -> store.stream(blob, key, new ByteArrayOutputStream()));

        byte[] otherPlain = Stores.write(store, other, key, Stores.body(100, 12), Stores.body(100, 13));
        Stores.replace(file(), Files.readAllBytes(Stores.fileOf(root, other)));
        assertCorrupted();
        assertThat(store.read(other, key, 0, Stores.MOST).data()).as("under its own name it still reads").isEqualTo(otherPlain);
        Stores.replace(file(), raw);
        assertThat(store.read(blob, key, 0, Stores.MOST).data()).isEqualTo(plain);
    }

    // TODO-CASE Nothing of the plain bytes shows on disk, and each segment is its length, IV, ciphertext and tag with the end mark last.
    @Test
    void theFileHoldsSegmentsAndNoPlainBytes() throws IOException {
        byte[] sentence = "The review report says that the ledger keeps its evidence outside the database.".getBytes(StandardCharsets.UTF_8);
        Stores.write(store, blob, key, Arrays.copyOfRange(sentence, 0, 10), Arrays.copyOfRange(sentence, 10, sentence.length));

        byte[] raw = Files.readAllBytes(file());
        for (int start = 0; start + 8 <= sentence.length; start++) {
            assertThat(new String(raw, StandardCharsets.ISO_8859_1)).doesNotContain(new String(sentence, start, 8, StandardCharsets.ISO_8859_1));
        }
        assertThat(Stores.segments(raw)).extracting(segment -> segment.length)
                .containsExactly(SegmentCipher.OVERHEAD + 10, SegmentCipher.OVERHEAD + sentence.length - 10, SegmentCipher.OVERHEAD);
        assertThat(store.list()).extracting(SegmentStore.StoredFile::folder, SegmentStore.StoredFile::name)
                .containsExactly(org.assertj.core.api.Assertions.tuple(blob.folder(), blob.name()));
    }

    // TODO-CASE Pages of any size and from any offset give the body back, a page that needs no segment body does not open it.
    @Test
    void anyPageReadsTheBodyBack() throws IOException {
        byte[] plain = Stores.write(store, blob, key, Stores.body(10, 21), Stores.body(300, 22), Stores.body(7, 23));

        for (int pageBytes : new int[] {10, 13, plain.length, Stores.MOST}) {
            ByteArrayOutputStream joined = new ByteArrayOutputStream();
            long offset = 0;
            while (offset < plain.length) {
                SegmentStore.Page page = store.read(blob, key, offset, pageBytes);
                assertThat(page.totalSize()).isEqualTo(plain.length);
                assertThat(page.offset()).isEqualTo(offset);
                joined.writeBytes(page.data());
                offset += page.data().length;
            }
            assertThat(joined.toByteArray()).as("pages of %d bytes", pageBytes).isEqualTo(plain);
        }
        for (int offset : new int[] {0, 9, 10, 11, 309, 310, 311, 316}) {
            assertThat(store.read(blob, key, offset, 5).data()).isEqualTo(Arrays.copyOfRange(plain, offset, Math.min(plain.length, offset + 5)));
        }
        assertThat(store.read(blob, key, plain.length, 5).data()).isEmpty();
        assertThat(store.read(blob, key, Long.MAX_VALUE - 2, 10).data()).isEmpty();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(store.stream(blob, key, out)).isEqualTo(plain.length);
        assertThat(out.toByteArray()).isEqualTo(plain);
        assertThat(store.verify(blob, key).sizeBytes()).isEqualTo(plain.length);

        // the body of the first segment is damaged: a page that does not need it is still read, which shows that it was not opened
        byte[] damaged = Files.readAllBytes(file());
        damaged[SegmentCipher.LENGTH_BYTES + SegmentCipher.IV_BYTES] ^= 1;
        Stores.replace(file(), damaged);
        assertThat(store.read(blob, key, 20, 5).data()).isEqualTo(Arrays.copyOfRange(plain, 20, 25));
        Stores.assertFails(CORRUPTED, () -> store.read(blob, key, 0, 5));
    }

    // TODO-CASE A failure of the caller's output stream is passed on as it is.
    @Test
    void aFailureOfTheOutputIsNotAStorageFailure() throws IOException {
        threeChunks(blob);
        IOException broken = new IOException("broken pipe");
        try (OutputStream failing = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw broken;
            }
        }) {
            assertThatThrownBy(() -> store.stream(blob, key, failing)).isSameAs(broken);
        }
    }

    // TODO-CASE An append while another channel holds the byte past the end is busy at once and appends nothing.
    @Test
    void aHeldLockMakesTheAppendAndTheFinishBusy() throws IOException {
        long stored = store.append(blob, key, 0, 0, CHUNK, Stores.sha(CHUNK));

        try (FileChannel holder = FileChannel.open(file(), StandardOpenOption.READ, StandardOpenOption.WRITE); FileLock lock = holder.tryLock(Long.MAX_VALUE - 1, 1, false)) {
            assertThat(lock).isNotNull();
            Stores.assertFails(BUSY, () -> store.append(blob, key, stored, 1, CHUNK, Stores.sha(CHUNK)));
            Stores.assertFails(BUSY, () -> store.finish(blob, key, stored, 1, CHUNK.length, Stores.sha(CHUNK)));
            assertThat(Files.size(file())).isEqualTo(stored);
        }
        assertThat(store.append(blob, key, stored, 1, CHUNK, Stores.sha(CHUNK))).isEqualTo(Files.size(file())).isGreaterThan(stored);
    }

    // TODO-CASE An append checks its chunk and the file, keeps an equal tail, refuses another one and writes over what a stopped write left.
    @Test
    void anAppendKeepsWhatIsRecorded() throws IOException {
        byte[] sha = Stores.sha(CHUNK);
        assertThatThrownBy(() -> store.append(blob, key, 0, 0, new byte[0], sha)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.append(blob, key, 0, 0, new byte[Stores.MOST + 1], sha)).isInstanceOf(IllegalArgumentException.class);

        assertThat(Stores.failureOf(CORRUPTED, () -> store.append(blob, key, 100, 1, CHUNK, sha)).detail()).isEqualTo("file-missing");
        assertThat(file()).as("no new empty file").doesNotExist();

        long size = store.append(blob, key, 0, 0, CHUNK, sha);
        assertThat(store.append(blob, key, 0, 0, CHUNK, sha)).isEqualTo(size);
        Stores.assertFails(CHUNK_CONFLICT, () -> store.append(blob, key, 0, 0, CHUNK, Stores.sha(new byte[] {1})));
        Stores.assertFails(CORRUPTED, () -> store.append(blob, key, size + 10, 1, CHUNK, sha));
        assertThat(store.recorded(blob, key, 0, size, 0)).isEqualTo(CHUNK);

        for (byte[] rest : List.of(new byte[2], ByteBuffer.allocate(8).putInt(999).array(), new byte[64])) {
            Stores.leaveTail(file(), size, rest);
            assertThat(store.append(blob, key, size, 1, CHUNK, sha)).as("%d bytes left", rest.length).isEqualTo(size + CHUNK.length + SegmentCipher.OVERHEAD)
                    .isEqualTo(Files.size(file()));
        }

        int whole = SegmentCipher.OVERHEAD + 4;
        int tooLong = Stores.MOST + SegmentCipher.OVERHEAD + 5;
        for (byte[] damaged : List.of(ByteBuffer.allocate(whole).putInt(whole - SegmentCipher.LENGTH_BYTES).array(), ByteBuffer.allocate(8).putInt(5).array(),
                ByteBuffer.allocate(8).putInt(-1).array(), ByteBuffer.allocate(8).putInt(Integer.MAX_VALUE).array(), new byte[tooLong], ByteBuffer.allocate(tooLong).putInt(1 << 24).array())) {
            Stores.leaveTail(file(), size, damaged);
            Stores.assertFails(CHUNK_CONFLICT, () -> store.append(blob, key, size, 1, CHUNK, sha));
            assertThat(Files.size(file())).as("the damaged file stays as it is").isEqualTo(size + damaged.length);
        }
    }

    // TODO-CASE A chunk for a finished file is a conflict whatever its permission bit says, also the first chunk sent again.
    @Test
    void aFinishedFileTakesNoChunk() throws IOException {
        byte[] sha = Stores.sha(CHUNK);
        long stored = store.append(blob, key, 0, 0, CHUNK, sha);
        store.finish(blob, key, stored, 1, CHUNK.length, sha);
        byte[] before = Files.readAllBytes(file());

        Stores.assertFails(CHUNK_CONFLICT, () -> store.append(blob, key, stored, 1, CHUNK, sha));
        Stores.assertFails(CHUNK_CONFLICT, () -> store.append(blob, key, 0, 0, CHUNK, sha));
        FileModes.makeWritable(file());
        Stores.assertFails(CHUNK_CONFLICT, () -> store.append(blob, key, stored, 1, CHUNK, sha));
        Stores.assertFails(CHUNK_CONFLICT, () -> store.append(blob, key, 0, 0, CHUNK, sha));
        assertThat(Files.readAllBytes(file())).isEqualTo(before);
    }

    // TODO-CASE A finish refuses a missing, cut, short, long, wrong or unrecorded content and leaves the bytes; a repeated finish changes nothing.
    @Test
    void aFinishChecksEverything() throws IOException {
        byte[] sha = Stores.sha(CHUNK);
        byte[] emptySha = Stores.sha(new byte[0]);
        Stores.assertFails(CORRUPTED, () -> store.finish(other, key, 0, 1, 0, emptySha));

        long size = store.append(blob, key, 0, 0, CHUNK, sha);
        Stores.assertFails(CORRUPTED, () -> store.finish(blob, key, size + 1, 1, CHUNK.length, sha));
        assertThat(Stores.failureOf(SHORT, () -> store.finish(blob, key, size, 1, CHUNK.length + 5L, sha)).values()).containsExactly(CHUNK.length, CHUNK.length + 5L);
        assertThat(Stores.failureOf(SIZE_MISMATCH, () -> store.finish(blob, key, size, 1, CHUNK.length - 1L, sha)).values()).containsExactly(CHUNK.length, CHUNK.length - 1L);
        Stores.assertFails(HASH_MISMATCH, () -> store.finish(blob, key, size, 1, CHUNK.length, emptySha));
        Stores.assertFails(CORRUPTED, () -> store.finish(blob, key, size, 0, CHUNK.length, sha));

        byte[] wrongLength = ByteBuffer.allocate(SegmentCipher.OVERHEAD).putInt(1).array();
        byte[] wrongTag = ByteBuffer.allocate(SegmentCipher.OVERHEAD).putInt(SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES).array();
        for (byte[] notTheEnd : List.of(wrongLength, wrongTag, ByteBuffer.allocate(8).putInt(999).array())) {
            Stores.leaveTail(file(), size, notTheEnd);
            // the end mark is the only thing shorter than a chunk that a finish writes over: these are a chunk that is not recorded
            Stores.assertFails(CHUNK_MISSING, () -> store.finish(blob, key, size, 1, CHUNK.length, sha));
            assertThat(Files.size(file())).isEqualTo(size + notTheEnd.length);
        }
        Stores.leaveTail(file(), size, new byte[0]);
        long finished = store.finish(blob, key, size, 1, CHUNK.length, sha);
        byte[] before = Files.readAllBytes(file());
        assertThat(finished).isEqualTo(size + SegmentCipher.OVERHEAD);
        Stores.assertReadOnly(file());
        FileModes.makeWritable(file());
        assertThat(store.finish(blob, key, size, 1, CHUNK.length, sha)).isEqualTo(finished);
        assertThat(Files.readAllBytes(file())).isEqualTo(before);
        Stores.assertReadOnly(file());
    }

    // TODO-CASE A chunk that was appended and not recorded makes a finish refuse without cutting it off, and a read-only bit does not close a file without an end mark.
    @Test
    void onlyTheEndMarkClosesAFile() throws IOException {
        byte[] sha = Stores.sha(CHUNK);
        long size = store.append(blob, key, 0, 0, CHUNK, sha);
        long longer = store.append(blob, key, size, 1, CHUNK, sha);
        FileModes.makeReadOnly(file());
        Stores.assertFails(CHUNK_MISSING, () -> store.finish(blob, key, size, 1, CHUNK.length, sha));
        assertThat(Files.size(file())).isEqualTo(longer);

        FileModes.makeReadOnly(file());
        byte[] both = Stores.joined(CHUNK, CHUNK);
        assertThat(store.finish(blob, key, longer, 2, both.length, Stores.sha(both))).isEqualTo(longer + SegmentCipher.OVERHEAD);
        assertThat(store.read(blob, key, 0, 100).data()).isEqualTo(both);
    }

    // TODO-CASE A finish that was stopped while it wrote the end mark is finished by the next one.
    @ParameterizedTest
    @ValueSource(ints = {1, 4, 31, 32})
    void aStoppedFinishIsFinished(int written) throws IOException {
        byte[] sha = Stores.sha(CHUNK);
        SegmentCipher cipher = new SegmentCipher(new SecureRandom());
        for (boolean arrived : List.of(true, false)) {
            SegmentStore.Blob into = arrived ? blob : other;
            long stored = store.append(into, key, 0, 0, CHUNK, sha);
            byte[] end = cipher.seal(key, into.aadPrefix(), 1, true, new byte[0]);
            Stores.leaveTail(Stores.fileOf(root, into), stored, arrived ? Arrays.copyOf(end, written) : new byte[written]);

            assertThat(store.finish(into, key, stored, 1, CHUNK.length, sha)).isEqualTo(stored + SegmentCipher.OVERHEAD).isEqualTo(Files.size(Stores.fileOf(root, into)));
            assertThat(store.verify(into, key).sizeBytes()).isEqualTo(CHUNK.length);
        }
    }

    // TODO-CASE The first chunk makes the file and so does the finish of an upload with no chunk; a later finish of a missing file makes none.
    @Test
    void onlyAnUploadWithoutRecordedChunksMakesAFile() throws IOException {
        byte[] sha = Stores.sha(CHUNK);
        Stores.assertFails(CORRUPTED, () -> store.finish(blob, key, 100, 2, 2L * CHUNK.length, sha));
        assertThat(file()).doesNotExist();

        long finished = store.finish(other, key, 0, 0, 0, Stores.sha(new byte[0]));
        assertThat(Files.size(Stores.fileOf(root, other))).isEqualTo(finished);
        assertThat(store.read(other, key, 0, 10).data()).isEmpty();
    }

    // TODO-CASE A rekey writes a new read-only file and leaves the old one; a taken name is not overwritten and a damaged file leaves nothing new.
    @Test
    void aRekeyWritesANewFile() throws IOException {
        byte[] plain = threeChunks(blob);
        byte[] old = Files.readAllBytes(file());
        SecretKey fresh = Stores.key(32);

        store.rekey(blob, key, other, fresh);

        assertThat(store.read(other, fresh, 0, Stores.MOST).data()).isEqualTo(plain);
        assertThat(Files.readAllBytes(Stores.fileOf(root, other))).isNotEqualTo(old);
        assertThat(Files.readAllBytes(file())).isEqualTo(old);
        Stores.assertReadOnly(Stores.fileOf(root, other));
        byte[] sealed = Files.readAllBytes(Stores.fileOf(root, other));
        assertThat(Stores.failureOf(IO, () -> store.rekey(blob, key, other, fresh)).getCause()).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(Files.readAllBytes(Stores.fileOf(root, other))).isEqualTo(sealed);

        assertThat(store.remove(other)).isTrue();
        SegmentStore.Blob empty = Stores.blob("cc00000000000000000000000000000c");
        Stores.assertFails(CORRUPTED, () -> store.rekey(empty, key, other, fresh));
        SegmentCipher cipher = new SegmentCipher(new SecureRandom());
        for (byte[] damaged : List.of(Stores.joined(Stores.segments(old).get(0), Stores.segments(old).get(1)), new byte[0], new byte[] {0, 1},
                cipher.seal(key, blob.aadPrefix(), 0, true, CHUNK))) {
            Stores.replace(file(), damaged);
            assertCorrupted();
            Stores.assertFails(CORRUPTED, () -> store.stream(blob, key, new ByteArrayOutputStream()));
            Stores.assertFails(CORRUPTED, () -> store.rekey(blob, key, other, fresh));
            assertThat(store.exists(other)).isFalse();
        }
    }

    // TODO-CASE A missing file is damage for every reading call and reads refuse offsets and sizes outside their range.
    @Test
    void readingRefusesWhatCannotBe() {
        assertThat(Stores.failureOf(CORRUPTED, () -> store.stream(blob, key, new ByteArrayOutputStream())).detail()).isEqualTo("file-missing");
        Stores.assertFails(CORRUPTED, () -> store.read(blob, key, 0, 10));
        Stores.assertFails(CORRUPTED, () -> store.verify(blob, key));
        Stores.assertFails(CORRUPTED, () -> store.recorded(blob, key, 0, 40, 0));
        assertThatThrownBy(() -> store.read(blob, key, -1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.read(blob, key, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.read(blob, key, 0, Stores.MOST + 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.exists(new SegmentStore.Blob(Stores.QUARANTINE, "name", new byte[0]))).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE Quarantine, restore, purge and remove move or delete only what is asked for and never overwrite a name.
    @Test
    void filesAreMovedAndDeletedOneByOne() throws IOException {
        Stores.write(store, blob, key, CHUNK);
        Stores.write(store, other, key, CHUNK);

        store.quarantine(blob);
        assertThat(store.exists(blob)).isFalse();
        assertThat(store.listQuarantined()).extracting(SegmentStore.StoredFile::name).containsExactly(blob.name());
        store.quarantine(blob);
        store.restore(blob);
        assertThat(store.exists(blob)).isTrue();

        Path held = root.resolve(Stores.QUARANTINE).resolve(blob.name());
        Files.writeString(held, "collision");
        assertThat(Stores.failureOf(IO, () -> store.quarantine(blob)).getCause()).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(Stores.failureOf(IO, () -> store.restore(blob)).getCause()).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(held).hasContent("collision");
        Files.delete(held);

        store.quarantine(blob);
        store.quarantine(other);
        assertThat(store.purge(blob.name()::equals)).isEqualTo(1);
        assertThat(store.listQuarantined()).extracting(SegmentStore.StoredFile::name).containsExactly(other.name());
        assertThat(store.remove(blob)).isFalse();
        store.restore(other);
        assertThat(store.remove(other)).isTrue();
        assertThat(store.exists(other)).isFalse();
        store.restore(blob);
        assertThat(store.exists(blob)).isFalse();
    }

    // TODO-CASE A write has room only when the margin stays free after it, and a refusal names the three numbers.
    @Test
    void roomIsLeftForEverySize() {
        assertThat(SegmentStore.hasRoom(100, 36, 64)).isTrue();
        assertThat(SegmentStore.hasRoom(100, 37, 64)).isFalse();
        assertThat(SegmentStore.hasRoom(63, 0, 64)).isFalse();
        assertThat(SegmentStore.hasRoom(0, 0, 0)).isTrue();
        assertThat(SegmentStore.hasRoom(Long.MAX_VALUE, Long.MAX_VALUE, 0)).isTrue();
        assertThat(SegmentStore.hasRoom(Long.MAX_VALUE, Long.MAX_VALUE, 1)).isFalse();
        for (long unknown : new long[] {-1, -2, Long.MIN_VALUE}) {
            assertThat(SegmentStore.hasRoom(unknown, Long.MAX_VALUE, 64)).isFalse();
            assertThat(SegmentStore.hasRoom(unknown, 0, 0)).isFalse();
        }
        SegmentStoreException full = Stores.failureOf(FULL, () -> store.requireSpace(Long.MAX_VALUE));
        assertThat(full.values()).hasSize(3).startsWith(Long.MAX_VALUE).endsWith(0);
    }

    // TODO-CASE The upper bound counts the overhead of every segment a file can have and saturates instead of overflowing.
    @Test
    void theUpperBoundDoesNotOverflow() {
        long overhead = SegmentCipher.OVERHEAD;
        assertThat(SegmentStore.upperBound(0, 1, 4096, 2)).isEqualTo(overhead);
        assertThat(SegmentStore.upperBound(-5, 0, 4096, 2)).isEqualTo(overhead);
        assertThat(SegmentStore.upperBound(10, 1, 4096, 8)).isEqualTo(10 + 9 * overhead);
        assertThat(SegmentStore.upperBound(4097, 1, 4096, 1)).isEqualTo(4097 + 3 * overhead);
        assertThat(SegmentStore.upperBound(1_000_000, 2, 1000, 3)).isEqualTo(1_000_000 + (6 + 1000 + 2) * overhead);
        for (long huge : new long[] {Long.MAX_VALUE, Long.MAX_VALUE - 5, Long.MAX_VALUE - 4000}) {
            assertThat(SegmentStore.upperBound(huge, 1, 4096, 2)).isEqualTo(Long.MAX_VALUE);
        }
        assertThat(SegmentStore.upperBound(Long.MAX_VALUE, Long.MAX_VALUE, 1, Integer.MAX_VALUE)).isEqualTo(Long.MAX_VALUE);
        assertThatThrownBy(() -> SegmentStore.upperBound(1, 1, 0, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE A root that is a file or is missing where it may not be made is unsafe, and is made where it may.
    @Test
    void theRootIsAFolder() throws IOException {
        Path absent = work.resolve("absent");
        SegmentStore existingOnly = new SegmentStore(absent, Stores.files(work), new SegmentCipher(new SecureRandom()), Stores.options(false));
        Stores.assertFails(UNSAFE, existingOnly::prepare);
        Stores.assertFails(UNSAFE, () -> existingOnly.requireSpace(1));
        Stores.assertFails(IO, existingOnly::list);
        Stores.assertFails(IO, existingOnly::listQuarantined);
        assertThat(absent).doesNotExist();

        Path inTheWay = Files.writeString(work.resolve("a-file"), "not a folder");
        Stores.assertFails(UNSAFE, () -> Stores.store(work, inTheWay).requireSpace(1));
        assertThat(inTheWay).hasContent("not a folder");

        Path made = work.resolve("made").resolve("deeper");
        Stores.store(work, made).requireSpace(1);
        assertThat(made).isDirectory();
    }

    // TODO-CASE The text of a page and of a blob names no content, and pages compare by value.
    @Test
    void valuesCompareByContent() {
        SegmentStore.Page page = new SegmentStore.Page(new byte[] {1, 2, 3}, 10, 100);
        Object otherType = "not-a-page";
        assertThat(page).isEqualTo(new SegmentStore.Page(new byte[] {1, 2, 3}, 10, 100)).hasSameHashCodeAs(new SegmentStore.Page(new byte[] {1, 2, 3}, 10, 100))
                .isNotEqualTo(new SegmentStore.Page(new byte[] {1, 2, 3}, 11, 100)).isNotEqualTo(new SegmentStore.Page(new byte[] {1, 2, 3}, 10, 101))
                .isNotEqualTo(new SegmentStore.Page(new byte[] {1, 2, 4}, 10, 100)).isNotEqualTo(otherType);
        assertThat(new SegmentStore.Page(new byte[] {83, 69, 67}, 0, 3)).hasToString("Page[data=3 bytes, offset=0, totalSize=3]");
        assertThat(Stores.blob("aa1")).isEqualTo(Stores.blob("aa1")).hasSameHashCodeAs(Stores.blob("aa1")).isNotEqualTo(Stores.blob("aa2")).hasToString("Blob[aa/aa1]");
    }
}
