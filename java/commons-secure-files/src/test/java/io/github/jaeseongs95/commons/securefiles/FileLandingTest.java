// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.ChecksumMismatchException;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** A content of unknown origin lands in its file whole or not at all. */
@VeridgerKind("UNIT")
class FileLandingTest {

    private static final byte[] CONTENT = "the downloaded bytes".getBytes(StandardCharsets.UTF_8);
    private static final NewFile OVER_A_FILE = NewFile.of(PinnedDirectory.NewFileMode.PRIVATE).over(AtomicFiles.Existing.PLAIN_FILE);

    @TempDir
    Path work;

    private static void land(Path target, InputStream content) throws IOException {
        try (FileLanding landing = FileLanding.open(target, OVER_A_FILE)) {
            landing.write(content);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private List<String> entries() throws IOException {
        try (Stream<Path> listed = Files.list(work)) {
            return listed.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    // TODO-CASE A content of any length is written and replaces the file that is there, and no draft is left.
    @Test
    void aContentIsWrittenWhole() throws IOException {
        Path target = work.resolve("artifact");
        land(target, new ByteArrayInputStream(CONTENT));
        assertThat(target).hasBinaryContent(CONTENT);
        byte[] large = new byte[200_000];
        large[199_999] = 7;
        land(target, new ByteArrayInputStream(large));
        assertThat(target).hasBinaryContent(large);
        land(target, new ByteArrayInputStream(new byte[0]));

        assertThat(target).hasBinaryContent(new byte[0]);
        assertThat(entries()).containsExactly("artifact");
    }

    // TODO-CASE A content that breaks off is passed on as its own failure and leaves the target as it was and no part behind.
    @Test
    void aContentThatBreaksOffLeavesNothing() throws IOException {
        IOException broken = new IOException("connection reset");
        try (InputStream breaking = new InputStream() {
            private boolean first = true;

            @Override
            public int read() throws IOException {
                if (!first) {
                    throw broken;
                }
                first = false;
                return 1;
            }
        }) {
            Path target = work.resolve("artifact");

            assertThatThrownBy(() -> land(target, breaking)).isSameAs(broken);
            assertThat(entries()).isEmpty();
            Files.writeString(target, "keep");
            assertThatThrownBy(() -> land(target, breaking)).isSameAs(broken);
            assertThat(target).hasContent("keep");
            assertThat(entries()).containsExactly("artifact");
        }
    }

    // TODO-CASE A verified content is kept only with the declared size and digest.
    @Test
    void aVerifiedContentMatchesItsDigest() throws IOException {
        Path target = Files.writeString(work.resolve("artifact"), "keep");
        try (FileLanding landing = FileLanding.open(target, OVER_A_FILE)) {
            for (long size : new long[] {CONTENT.length - 1, CONTENT.length + 1}) {
                assertThatThrownBy(() -> landing.writeVerified(new ByteArrayInputStream(CONTENT), size, sha256(CONTENT))).isInstanceOf(ChecksumMismatchException.class);
            }
            assertThatThrownBy(() -> landing.writeVerified(new ByteArrayInputStream(CONTENT), CONTENT.length, sha256(new byte[0]))).isInstanceOf(ChecksumMismatchException.class);
            assertThatThrownBy(() -> landing.writeVerified(new ByteArrayInputStream(CONTENT), -1, sha256(CONTENT))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> landing.writeVerified(new ByteArrayInputStream(CONTENT), 1, "no digest")).isInstanceOf(IllegalArgumentException.class);
            assertThat(target).hasContent("keep");

            landing.writeVerified(new ByteArrayInputStream(CONTENT), CONTENT.length, sha256(CONTENT).toUpperCase(java.util.Locale.ROOT));
        }
        assertThat(target).hasBinaryContent(CONTENT);
        assertThat(entries()).containsExactly("artifact");
    }

    // TODO-CASE A target that is a folder, lies in no folder or is there where nothing may be replaced is refused before the content is asked for.
    @Test
    void aTargetThatMayNotBeReplacedIsRefused() throws IOException {
        Path folder = Files.createDirectory(work.resolve("already-a-folder"));
        assertThatThrownBy(() -> FileLanding.open(folder, OVER_A_FILE).close()).isInstanceOf(TargetWriteException.class);
        assertThatThrownBy(() -> FileLanding.open(work.resolve("missing-parent/file"), OVER_A_FILE).close()).isInstanceOf(TargetWriteException.class);

        NewFile onlyNew = OVER_A_FILE.over(AtomicFiles.Existing.NOTHING);
        Path there = Files.writeString(work.resolve("there"), "keep");
        assertThatThrownBy(() -> FileLanding.open(there, onlyNew).close()).isInstanceOf(TargetWriteException.class);

        Path appears = work.resolve("appears");
        try (FileLanding landing = FileLanding.open(appears, onlyNew)) {
            Files.writeString(appears, "first");
            assertThatThrownBy(() -> landing.write(new ByteArrayInputStream(CONTENT))).isInstanceOf(TargetWriteException.class)
                    .hasCauseInstanceOf(FileAlreadyExistsException.class);
        }
        assertThat(appears).hasContent("first");
        assertThat(there).hasContent("keep");
    }

    // TODO-CASE A file that has a second name is refused before the content is asked for.
    @Test
    void aTargetWithASecondNameIsRefused() throws IOException {
        try (DirectoryStream<Path> folder = Files.newDirectoryStream(work)) {
            assumeFalse(folder instanceof SecureDirectoryStream, "this host does not tell the names of a file");
        }
        Path target = Files.writeString(work.resolve("artifact"), "installed");
        Path second = Files.createLink(work.resolve("second"), target);

        assertThatThrownBy(() -> FileLanding.open(target, OVER_A_FILE).close()).isInstanceOf(TargetWriteException.class);
        assertThat(second).hasContent("installed");
    }

    // TODO-CASE A folder is no target of a landing that replaces any file, which is told before the content is asked for.
    @Test
    void aFolderIsNotReplacedByAnyLanding() throws IOException {
        Path folder = Files.createDirectory(work.resolve("artifact"));
        NewFile overAny = NewFile.of(PinnedDirectory.NewFileMode.PRIVATE).over(AtomicFiles.Existing.ANY_FILE);

        assertThatThrownBy(() -> FileLanding.open(folder, overAny).close()).isInstanceOf(TargetWriteException.class)
                .cause().hasMessageContaining("is a folder");
        assertThat(work).isDirectoryContaining(folder::equals);
    }

    // TODO-CASE A target below a link, also when a parent step follows the link, is refused and nothing is written behind the link.
    @Test
    void aTargetReachedThroughALinkIsRefused() throws IOException {
        Path outside = Files.createDirectories(work.resolve("outside/inner"));
        Path inside = Files.createDirectory(work.resolve("inside"));
        Path link = inside.resolve("link");
        LinkFixtures.directoryLinkOrSkip(link, outside);

        String linked = "symbolic link or reparse point";
        Map<Path, String> reasons = Map.of(link.resolve("a"), linked, link, linked, link.resolve("../a"), "steps back over a link");
        reasons.forEach((target, reason) -> assertThatThrownBy(() -> FileLanding.open(target, OVER_A_FILE).close()).as(target.toString())
                .isInstanceOf(TargetWriteException.class).cause().isNotInstanceOf(NoSuchFileException.class).hasMessageContaining(reason));
        assertThat(outside).isEmptyDirectory();
        assertThat(work.resolve("outside/a")).doesNotExist();
        assertThat(inside.resolve("a")).doesNotExist();
    }

    // TODO-CASE A device name, a path relative to a drive and a path without a file name are no targets.
    @ParameterizedTest
    @ValueSource(strings = {"NUL", "con.jar", "COM1.jar", "C:relative.jar", "..", "."})
    void aPathThatIsNoPlainFileIsRefused(String target) {
        assertThatThrownBy(() -> FileLanding.open(Path.of(target), OVER_A_FILE).close()).isInstanceOf(TargetWriteException.class)
                .hasMessage("the target is not a plain file path");
    }
}
