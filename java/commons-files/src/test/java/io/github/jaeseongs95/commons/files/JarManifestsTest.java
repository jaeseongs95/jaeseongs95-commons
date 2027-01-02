// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The version a JAR names in its manifest, read within a size and through no link. */
@VeridgerKind("CLI")
class JarManifestsTest {
    private static final int ROOM = 1024;

    @TempDir
    private Path folder;

    private Path jar(String entryName, String text) throws IOException {
        Path jar = Files.createTempFile(folder, "program", ".jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry(entryName));
            zip.write(text.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }

    private Path jar(String attributes) throws IOException {
        return jar("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n" + attributes);
    }

    // TODO-CASE the version is read as the manifest format has it, also from a line that goes on, without blanks around it
    @Test
    void theVersionIsReadAsTheManifestFormatHasIt() throws IOException {
        assertEquals(Optional.of("17.2.10"), JarManifests.implementationVersion(jar("Implementation-Version: 17.2\r\n .10\r\n"), ROOM));
        assertEquals(Optional.of("17.2.0-SNAPSHOT"), JarManifests.implementationVersion(jar("Implementation-Version: 17.2.0-SNAPSHOT \r\n"), ROOM));
    }

    // TODO-CASE a JAR without a manifest, or whose manifest names no version, has none
    @Test
    void aJarWithoutAVersionHasNone() throws IOException {
        assertEquals(Optional.empty(), JarManifests.implementationVersion(jar("Implementation-Title: program\r\n"), ROOM));
        assertEquals(Optional.empty(), JarManifests.implementationVersion(jar("program.txt", "x"), ROOM));
    }

    // TODO-CASE a manifest of exactly the allowed size is read and one byte more is refused
    @Test
    void aManifestLargerThanAllowedIsRefused() throws IOException {
        String text = "Manifest-Version: 1.0\r\nImplementation-Version: 1.2.3\r\n";
        Path jar = jar("META-INF/MANIFEST.MF", text);

        assertEquals(Optional.of("1.2.3"), JarManifests.implementationVersion(jar, text.length()));
        assertThrows(IOException.class, () -> JarManifests.implementationVersion(jar, text.length() - 1));
        assertThrows(IllegalArgumentException.class, () -> JarManifests.implementationVersion(jar, -1));
        assertThrows(IllegalArgumentException.class, () -> JarManifests.implementationVersion(jar, Integer.MAX_VALUE));
    }

    // TODO-CASE a folder, a file that is no zip and a JAR below a link are refused
    @Test
    void whatIsNoPlainJarIsRefused() throws IOException {
        Path target = Files.createDirectory(folder.resolve("real"));
        Path jar = Files.move(jar("Implementation-Version: 1.2.3\r\n"), target.resolve("program.jar"));
        Path link = folder.resolve("link");
        LinkFixtures.directoryLink(link, target);
        Path text = Files.writeString(folder.resolve("text.jar"), "no zip");

        assertThrows(IOException.class, () -> JarManifests.implementationVersion(target, ROOM));
        assertThrows(ZipException.class, () -> JarManifests.implementationVersion(text, ROOM));
        assertThrows(IOException.class, () -> JarManifests.implementationVersion(link.resolve("program.jar"), ROOM));
        assertEquals(Optional.of("1.2.3"), JarManifests.implementationVersion(jar, ROOM));
    }
}
