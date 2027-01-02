// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** Copies of a file that a writer may still hold open. */
@VeridgerKind("UNIT")
class GrowingFilesTest {

    @TempDir
    Path root;

    // TODO-CASE a file that a writer keeps growing is copied no further than it was when asked, and counts as failed
    @Test
    void aGrowingFileIsNotCopiedWithoutEnd() throws IOException {
        ByteArrayOutputStream copy = new ByteArrayOutputStream();

        assertThat(GrowingFiles.copyAsItStands(new Endless(5), copy, 5)).isFalse();

        assertThat(copy.size()).isEqualTo(5);
        Path file = Files.writeString(root.resolve("made"), "cache");
        try (SeekableByteChannel whole = Files.newByteChannel(file)) {
            copy.reset();
            assertThat(GrowingFiles.copyAsItStands(whole, copy, 5)).isTrue();
        }
        assertThat(copy.toString(StandardCharsets.UTF_8)).isEqualTo("cache");
    }

    // TODO-CASE a file of as many bytes as the limit is copied, and one byte more is refused with nothing written
    @Test
    void aFileAboveTheLimitIsNotCopied() throws IOException {
        Path made = Files.writeString(root.resolve("made"), "cache");
        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        try (SeekableByteChannel from = Files.newByteChannel(made)) {
            assertThat(GrowingFiles.copyAsItStands(from, copy, 4)).isFalse();
            assertThat(copy.size()).isZero();
            assertThat(GrowingFiles.copyAsItStands(from, copy, 5)).isTrue();
            assertThatThrownBy(() -> GrowingFiles.copyAsItStands(from, copy, -1)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(copy.toString(StandardCharsets.UTF_8)).isEqualTo("cache");
    }

    // TODO-CASE a copy that is refused, cut short or failing leaves no file behind
    @Test
    void aCopyThatIsNotWholeIsRemoved() throws IOException {
        Path kept = root.resolve("app.aot");

        assertThat(GrowingFiles.keepWhole(new Endless(6), kept, 5)).isFalse();
        assertThat(kept).doesNotExist();
        assertThat(GrowingFiles.keepWhole(new Endless(5), kept, 5)).isFalse();
        assertThat(kept).doesNotExist();
        assertThatThrownBy(() -> GrowingFiles.keepWhole(new Unreadable(), kept, 5)).isInstanceOf(IOException.class);
        assertThat(kept).doesNotExist();

        Path made = Files.writeString(root.resolve("made"), "cache");
        try (SeekableByteChannel from = Files.newByteChannel(made)) {
            assertThat(GrowingFiles.keepWhole(from, kept, 5)).isTrue();
        }
        assertThat(kept).hasContent("cache");
    }

    /** A file of {@code size} bytes that a writer keeps adding to: every read finds more. */
    private record Endless(long size) implements SeekableByteChannel {

        @Override
        public int read(ByteBuffer target) {
            int count = target.remaining();
            target.position(target.limit());
            return count;
        }

        @Override
        public int write(ByteBuffer source) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long position() {
            return 0;
        }

        @Override
        public SeekableByteChannel position(long newPosition) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SeekableByteChannel truncate(long newSize) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public void close() {
            // nothing to close
        }
    }

    /** A file of five bytes that cannot be read. */
    private record Unreadable() implements SeekableByteChannel {

        @Override
        public long size() {
            return 5;
        }

        @Override
        public int read(ByteBuffer target) throws IOException {
            throw new IOException("unreadable");
        }

        @Override
        public int write(ByteBuffer source) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long position() {
            return 0;
        }

        @Override
        public SeekableByteChannel position(long newPosition) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SeekableByteChannel truncate(long newSize) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public void close() {
            // nothing to close
        }
    }
}
