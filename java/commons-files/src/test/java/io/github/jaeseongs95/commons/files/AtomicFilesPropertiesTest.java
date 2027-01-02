// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Writing a properties file whole ({@link AtomicFiles#replaceWithProperties}), with real files in a temporary folder. Case table (input: what is at the name; expected: the file and the folder after):
 * <ol>
 * <li>nothing, then the file that made: it is replaced whole, and the folder holds the new file alone</li>
 * <li>a folder with a file in it (a move onto it fails on every system): an {@link IOException}, the folder is as it was and no draft is left beside it</li>
 * </ol>
 */
@VeridgerKind("UNIT")
class AtomicFilesPropertiesTest {
    @TempDir
    Path folder;

    @Test
    @VeridgerCase("CF-TC-UNIT-0592")
    void anOlderFileIsReplacedWhole() throws IOException {
        Path file = folder.resolve("state.properties");
        AtomicFiles.replaceWithProperties(file, properties("port", "1", "pid", "7"), "first");

        AtomicFiles.replaceWithProperties(file, properties("port", "2"), "second");

        Properties read = read(file);
        assertEquals("2", read.getProperty("port"));
        assertNull(read.getProperty("pid"), "the new file is the new properties alone, not a merge");
        assertEquals(List.of(file), entries());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0593")
    void aMoveThatFailsLeavesTheNameAsItWasAndNoDraft() throws IOException {
        Path file = folder.resolve("state.properties");
        Files.createDirectory(file);
        Path kept = Files.writeString(file.resolve("kept.txt"), "kept");

        assertThrows(IOException.class, () -> AtomicFiles.replaceWithProperties(file, properties("port", "1"), "refused"));

        assertTrue(Files.isDirectory(file));
        assertEquals("kept", Files.readString(kept));
        assertEquals(List.of(file), entries(), "the draft is removed when the move fails");
    }

    private static Properties properties(String... pairs) {
        Properties properties = new Properties();
        for (int i = 0; i < pairs.length; i += 2) {
            properties.setProperty(pairs[i], pairs[i + 1]);
        }
        return properties;
    }

    private static Properties read(Path file) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        }
        return properties;
    }

    private List<Path> entries() throws IOException {
        try (Stream<Path> listed = Files.list(folder)) {
            return listed.sorted().toList();
        }
    }
}
