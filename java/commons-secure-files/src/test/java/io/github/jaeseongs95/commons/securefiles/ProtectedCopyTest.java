// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FreeSpace;
import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** A copy that is as protected as its source. */
@VeridgerKind("UNIT")
class ProtectedCopyTest {

    @TempDir
    Path folder;

    private List<String> names() throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.map(entry -> String.valueOf(entry.getFileName())).sorted().toList();
        }
    }

    // TODO-CASE a copy has the bytes of the source and its mode or its access list
    @Test
    void aCopyKeepsTheAccessOfTheSource() throws IOException {
        Path source = Files.writeString(folder.resolve("source"), "bytes");
        boolean posix = FileKind.of(source).orElseThrow() == FileKind.POSIX;
        if (posix) {
            Files.setPosixFilePermissions(source, PosixFilePermissions.fromString("r--r-----"));
        } else {
            ForeignAccess.grantRead(source);
        }
        Path target = folder.resolve("target");

        ProtectedCopy.copy(source, target);

        assertThat(target).hasContent("bytes");
        if (posix) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(target))).isEqualTo("r--r-----");
        } else {
            assertThat(AclAccess.read(target)).isEqualTo(AclAccess.read(source));
        }
        assertThat(names()).containsExactly("source", "target");
    }

    // TODO-CASE a target that is there is not replaced, and a source behind a link is not copied
    @Test
    void nothingIsReplacedAndNoLinkIsFollowed() throws IOException {
        Path source = Files.writeString(folder.resolve("source"), "bytes");
        Path target = Files.writeString(folder.resolve("target"), "other");

        assertThatThrownBy(() -> ProtectedCopy.copy(source, target)).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(target).hasContent("other");
        assertThat(names()).containsExactly("source", "target");

        Path real = Files.createDirectory(folder.resolve("real"));
        Files.writeString(real.resolve("inner"), "bytes");
        Path link = folder.resolve("linked");
        LinkFixtures.directoryLink(link, real);
        assertThatThrownBy(() -> ProtectedCopy.copy(link.resolve("inner"), folder.resolve("copied"))).isInstanceOf(FileSystemException.class);
        assertThat(folder.resolve("copied")).doesNotExist();
    }

    // TODO-CASE a volume without room for the source refuses the copy before anything is written
    @Test
    void aCopyThatCannotFitIsRefused() throws IOException {
        Path source = Files.writeString(folder.resolve("source"), "bytes");
        FreeSpace.Usable full = asked -> 4;

        assertThatThrownBy(() -> ProtectedCopy.copy(source, folder.resolve("target"), full, UnaryOperator.identity()))
                .isInstanceOf(FileSystemException.class).hasMessageContaining("needs 5");

        assertThat(names()).containsExactly("source");
    }

    // TODO-CASE a source that grows while it is copied gives no copy
    @Test
    void aGrowingSourceGivesNoCopy() throws IOException {
        Path source = Files.writeString(folder.resolve("source"), "bytes");
        UnaryOperator<OutputStream> growing = out -> new FilterOutputStream(out) {
            private boolean grown;

            @Override
            public void write(byte[] bytes, int offset, int length) throws IOException {
                out.write(bytes, offset, length);
                if (!grown) {
                    grown = true;
                    // refused by a system that lets no one write a file that is open for the copy, which ends the copy as well
                    Files.writeString(source, "more", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
                }
            }
        };

        assertThatThrownBy(() -> ProtectedCopy.copy(source, folder.resolve("target"), FreeSpace.OF_THE_VOLUME, growing))
                .isInstanceOf(IOException.class);

        assertThat(names()).containsExactly("source");
    }
}
