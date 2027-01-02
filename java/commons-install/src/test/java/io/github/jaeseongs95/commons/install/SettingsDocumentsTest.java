// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.securefiles.NewFile;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory.NewFileMode;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** One key added to a settings file of the owner. */
@VeridgerKind("UNIT")
class SettingsDocumentsTest {

    private static final String HEADER = "The settings of the owner.";
    private static final String COMMENT = "Added by the test.";
    private static final String KEY = "app.attachments.active-key-id";
    private static final String ADDED = "# Added by the test.\napp.attachments.active-key-id: 'key-1'\n";
    private static final NewFile PRIVATE = NewFile.of(NewFileMode.PRIVATE);

    @TempDir
    Path tmp;

    private static void append(Path file, NewFile as, int maxBytes) throws IOException {
        SettingsDocuments.append(file, HEADER, COMMENT, KEY, "key-1", maxBytes, as);
    }

    private static long entries(Path folder) throws IOException {
        try (Stream<Path> found = Files.list(folder)) {
            return found.count();
        }
    }

    // TODO-CASE the key is its own document after what is there, and a new or blank file gets no document mark
    @Test
    void theKeyIsADocumentOfItsOwn() {
        assertThat(SettingsDocuments.appended(null, HEADER, COMMENT, KEY, "key-1")).isEqualTo("# " + HEADER + "\n" + ADDED);
        assertThat(SettingsDocuments.appended("", HEADER, COMMENT, KEY, "key-1")).isEqualTo(ADDED);
        assertThat(SettingsDocuments.appended("\n", HEADER, COMMENT, KEY, "key-1")).isEqualTo("\n" + ADDED);
        assertThat(SettingsDocuments.appended("a: 1\n", HEADER, COMMENT, KEY, "key-1")).isEqualTo("a: 1\n---\n" + ADDED);
        assertThat(SettingsDocuments.appended("a: 1\n...", HEADER, COMMENT, KEY, "key-1")).isEqualTo("a: 1\n...\n---\n" + ADDED);
        assertThat(SettingsDocuments.appended("", HEADER, COMMENT, KEY, "it's")).endsWith(KEY + ": 'it''s'\n");
    }

    // TODO-CASE a value, key or comment that would add a line or another key is refused
    @Test
    void aValueCannotAddALine() {
        assertThatThrownBy(() -> SettingsDocuments.appended("", HEADER, COMMENT, KEY, "a\nb: c")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SettingsDocuments.appended("", HEADER, "x\ny: 1", KEY, "a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SettingsDocuments.appended("", HEADER, COMMENT, "a: b", "a")).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a file is made and then added to, and no temporary file stays
    @Test
    void theFileIsMadeAndAddedTo() throws IOException {
        Path file = tmp.resolve("local.yaml");

        append(file, PRIVATE, 1024);
        assertThat(file).hasContent("# " + HEADER + "\n" + ADDED);

        Files.writeString(file, "a: 1\n");
        append(file, PRIVATE, 1024);
        assertThat(file).hasContent("a: 1\n---\n" + ADDED);
        assertThat(entries(tmp)).isOne();
    }

    // TODO-CASE an edit made while the setting is added is refused and stays
    @Test
    void anEditMadeMeanwhileStays() throws IOException {
        Path file = Files.writeString(tmp.resolve("local.yaml"), "a: 1\n");
        NewFile edited = PRIVATE.protectedBy((SettledProtection) () -> Files.writeString(file, "a: 2\n"));

        assertThatThrownBy(() -> append(file, edited, 1024)).isInstanceOf(SettingsDocuments.ConcurrentEditException.class);

        assertThat(file).hasContent("a: 2\n");
        assertThat(entries(tmp)).isOne();
    }

    // TODO-CASE a file that comes while a new one is written is refused and stays
    @Test
    void aFileThatAppearsStays() throws IOException {
        Path file = tmp.resolve("local.yaml");
        NewFile appearing = PRIVATE.protectedBy((SettledProtection) () -> Files.writeString(file, "a: 2\n"));

        assertThatThrownBy(() -> append(file, appearing, 1024)).isInstanceOf(SettingsDocuments.ConcurrentEditException.class);

        assertThat(file).hasContent("a: 2\n");
        assertThat(entries(tmp)).isOne();
    }

    // TODO-CASE a path without a folder, a missing folder, a file as the folder and a link above the folder are refused
    @Test
    void anUnsafeFolderIsRefused() throws IOException {
        assertThatThrownBy(() -> append(tmp.toAbsolutePath().getRoot(), PRIVATE, 1024)).hasMessageContaining("without parent directory");
        assertThatThrownBy(() -> append(tmp.resolve("missing/local.yaml"), PRIVATE, 1024)).hasMessageContaining("unsafe settings directory");
        Path notFolder = Files.writeString(tmp.resolve("file"), "x");
        assertThatThrownBy(() -> append(notFolder.resolve("local.yaml"), PRIVATE, 1024)).hasMessageContaining("unsafe settings directory");

        Path real = Files.createDirectories(tmp.resolve("real/etc"));
        LinkFixtures.directoryLink(tmp.resolve("linked"), tmp.resolve("real"));
        assertThatThrownBy(() -> append(tmp.resolve("linked/etc/local.yaml"), PRIVATE, 1024)).hasMessageContaining("ancestor");
        assertThat(real).isEmptyDirectory();
    }

    // TODO-CASE a file above the limit, one that is no UTF-8, a folder at the name and a linked folder are refused and unchanged
    @Test
    void anUnsafeFileIsRefused() throws IOException {
        Path etc = Files.createDirectory(tmp.resolve("etc"));
        Path file = Files.writeString(etc.resolve("local.yaml"), "a: 1\n");
        assertThatThrownBy(() -> append(file, PRIVATE, 4)).isInstanceOf(IOException.class).hasMessageContaining("oversized");
        assertThat(file).hasContent("a: 1\n");
        append(file, PRIVATE, 5);

        byte[] latin1 = "# caf\u00e9\n".getBytes(ISO_8859_1);
        Files.write(file, latin1);
        assertThatThrownBy(() -> append(file, PRIVATE, 1024)).hasMessageContaining("not valid UTF-8");
        assertThat(file).hasBinaryContent(latin1);

        Path folder = Files.createDirectory(etc.resolve("folder.yaml"));
        assertThatThrownBy(() -> append(folder, PRIVATE, 1024)).hasMessageContaining("unsafe settings file");

        Path linked = tmp.resolve("linked");
        LinkFixtures.directoryLink(linked, etc);
        assertThatThrownBy(() -> append(linked.resolve("other.yaml"), PRIVATE, 1024)).hasMessageContaining("unsafe settings directory");
        assertThat(etc.resolve("other.yaml")).doesNotExist();
    }
}
