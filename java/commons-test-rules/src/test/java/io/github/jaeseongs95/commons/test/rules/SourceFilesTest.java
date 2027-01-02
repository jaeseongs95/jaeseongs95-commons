// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The files that a source rule reads. */
@VeridgerKind("UNIT")
class SourceFilesTest {

    // TODO-CASE a skipped folder is not entered, unless it is the root, and the endings choose the files
    @Test
    void skippedFoldersAreNotEntered(@TempDir Path dir) throws IOException {
        Path root = Files.createDirectory(dir.resolve("build"));
        Path kept = Files.writeString(root.resolve("a.java"), "");
        Path other = Files.writeString(root.resolve("b.txt"), "");
        Files.writeString(Files.createDirectory(root.resolve("build")).resolve("c.java"), "");
        Files.writeString(Files.createDirectory(root.resolve("inner")).resolve(".git"), "");

        assertThat(SourceFiles.under(root, Set.of("build", ".git"), ".java")).containsExactly(kept);
        assertThat(SourceFiles.under(root, Set.of("build", ".git"))).containsExactly(kept, other);
        assertThat(SourceFiles.under(kept, Set.of(), ".java")).containsExactly(kept);
        assertThatThrownBy(() -> SourceFiles.under(dir.resolve("missing"), Set.of())).isInstanceOf(UncheckedIOException.class);
    }
}
