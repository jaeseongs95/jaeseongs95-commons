// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory.NewFileMode;

/** The entries of a folder held by a directory stream, on a file system in memory that has such streams on every host. */
@VeridgerKind("UNIT")
class PinnedDirectoryEntriesTest {

    /** The stream of paths as a type of its own, which a proxy can implement. */
    private interface PathStream extends SecureDirectoryStream<Path> {
    }

    private static FileSystem unix() {
        return Jimfs.newFileSystem(Configuration.unix().toBuilder().setAttributeViews("basic", "owner", "posix", "unix").build());
    }

    private static List<String> names(Path folder) throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.map(entry -> String.valueOf(entry.getFileName())).sorted().toList();
        }
    }

    // TODO-CASE a new file that may replace nothing gets a free name and leaves no draft
    @Test
    void aNewFileGetsAFreeName() throws IOException {
        try (FileSystem files = unix()) {
            Path folder = Files.createDirectory(files.getPath("/pinned"));
            NewFile file = NewFile.of(NewFileMode.PRIVATE).over(AtomicFiles.Existing.NOTHING);
            try (PinnedDirectory pinned = PinnedDirectory.open(folder)) {
                pinned.writeAtomic("target.txt", file, out -> out.write(1));

                assertThat(names(folder)).containsExactly("target.txt");
                assertThat(folder.resolve("target.txt")).hasBinaryContent(new byte[] {1});
                assertThatThrownBy(() -> pinned.writeAtomic("target.txt", file, out -> out.write(2)))
                        .isInstanceOf(FileAlreadyExistsException.class);
                assertThat(folder.resolve("target.txt")).hasBinaryContent(new byte[] {1});
            }
        }
    }

    // TODO-CASE a file that takes a free name after the last look at it is not replaced
    @Test
    void aFileThatComesInBetweenIsNotReplaced() throws IOException {
        try (FileSystem files = unix()) {
            Path folder = Files.createDirectory(files.getPath("/pinned"));
            Path target = folder.resolve("target.txt");
            BasicFileAttributes itself = Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            try (DirectoryStream<Path> opened = Files.newDirectoryStream(folder)) {
                AtomicInteger looks = new AtomicInteger();
                // the name is looked at before the file is written and again before it gets the name; what follows is the last look at the draft
                SecureDirectoryStream<Path> stream = (PathStream) Proxy.newProxyInstance(PathStream.class.getClassLoader(),
                        new Class<?>[] {PathStream.class}, (_, method, args) -> {
                            if ("getFileAttributeView".equals(method.getName()) && args.length > 1) {
                                String name = args[0].toString();
                                if ("target.txt".equals(name)) {
                                    looks.incrementAndGet();
                                } else if (looks.get() == 2 && name.startsWith("..pinned-") && Files.notExists(target)) {
                                    Files.writeString(target, "theirs");
                                }
                            }
                            try {
                                return method.invoke(opened, args);
                            } catch (InvocationTargetException failed) {
                                throw failed.getCause();
                            }
                        });
                try (PinnedDirectory pinned = SecureDirectoryStreamPinnedDirectory.create(folder, itself, stream)) {
                    assertThatThrownBy(() -> pinned.writeAtomic("target.txt", NewFile.of(NewFileMode.PRIVATE).over(AtomicFiles.Existing.NOTHING),
                            out -> out.write(1))).isInstanceOf(FileAlreadyExistsException.class);
                }

                assertThat(target).hasContent("theirs");
                assertThat(names(folder)).containsExactly("target.txt");
            }
        }
    }

    // TODO-CASE a file held by a directory stream is copied at its size and refused when it grows or shrinks
    @Test
    void copiesAtTheSizeOfTheOpenFile() throws IOException {
        byte[] content = new byte[200_003];
        new Random(13).nextBytes(content);
        try (FileSystem files = unix()) {
            Path folder = Files.createDirectory(files.getPath("/pinned"));
            Path file = Files.write(folder.resolve("large.bin"), content);
            try (PinnedDirectory pinned = PinnedDirectory.open(folder); ByteArrayOutputStream copy = new ByteArrayOutputStream();
                    OutputStream grows = changing(() -> Files.writeString(file, "more", StandardCharsets.UTF_8, StandardOpenOption.APPEND));
                    OutputStream shrinks = changing(() -> Files.write(file, new byte[0]))) {
                assertThat(pinned.copySizedTo("large.bin", copy)).isEqualTo(content.length);
                assertThat(copy.toByteArray()).isEqualTo(content);

                assertThatThrownBy(() -> pinned.copySizedTo("large.bin", grows)).isInstanceOf(FileSystemException.class)
                        .hasMessageContaining("grew while it was copied");
                assertThatThrownBy(() -> pinned.copySizedTo("large.bin", shrinks)).isInstanceOf(FileSystemException.class)
                        .hasMessageContaining("shrank while it was copied");
            }
        }
    }

    // TODO-CASE a second name of a file is told by the link count of the unix view
    @Test
    void aSecondNameIsToldByTheLinkCount() throws IOException {
        try (FileSystem files = unix()) {
            Path file = Files.createFile(files.getPath("/file"));
            Path folder = Files.createDirectory(files.getPath("/folder"));

            assertThat(PinnedDirectory.hasOtherNames(file)).isFalse();
            Files.createLink(files.getPath("/second"), file);
            assertThat(PinnedDirectory.hasOtherNames(file)).isTrue();
            assertThat(PinnedDirectory.hasOtherNames(folder)).isFalse();
            assertThat(PinnedDirectory.hasOtherNames(files.getPath("/missing"))).isFalse();
        }
    }

    /** A change of the file that is being copied. */
    @FunctionalInterface
    private interface Change {

        void make() throws IOException;
    }

    /** An output that changes the copied file when the first piece arrives. */
    private static OutputStream changing(Change change) {
        return new OutputStream() {
            private boolean changed;

            @Override
            public void write(int value) throws IOException {
                write(new byte[] {(byte) value}, 0, 1);
            }

            @Override
            public void write(byte[] bytes, int offset, int length) throws IOException {
                if (!changed) {
                    changed = true;
                    change.make();
                }
            }
        };
    }
}
