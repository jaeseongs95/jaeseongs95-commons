// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The two looks at a file that is read after it was checked. */
@VeridgerKind("UNIT")
class PlainFileTest {

    /** A fake identity that is the same on every host: the content of the file. */
    private static final PathGuards.FileKeys KEYS = (file, _) -> Files.readString(file, StandardCharsets.ISO_8859_1);

    @TempDir
    Path tmp;

    // TODO-CASE the file that was looked at is opened and gives its bytes
    @Test
    void opensTheFileThatWasLookedAt() throws IOException {
        Path file = Files.write(tmp.resolve("a.bin"), new byte[] {1, 2, 3});

        try (FileChannel channel = PlainFile.inspect(file, KEYS).open(file, KEYS)) {
            ByteBuffer read = ByteBuffer.allocate(8);
            assertEquals(3, channel.read(read));
        }
    }

    // TODO-CASE another file of the same size that took the place of the one that was looked at is refused
    @Test
    void refusesAFileSwappedInBetween() throws IOException {
        Path file = Files.write(tmp.resolve("a.bin"), new byte[] {1, 2, 3});
        PlainFile seen = PlainFile.inspect(file, KEYS);
        Path other = Files.write(tmp.resolve("b.bin"), new byte[] {4, 5, 6});
        Files.setLastModifiedTime(other, FileTime.from(Instant.parse("2020-01-01T00:00:00Z")));
        Files.move(other, file, StandardCopyOption.REPLACE_EXISTING);

        assertTrue(assertThrows(FileSystemException.class, () -> openAndClose(seen, file)).getMessage().contains("changed since it was checked"));
        // the refused channel is closed: Windows would not delete a file that is still open
        Files.delete(file);
    }

    // TODO-CASE another file with the size and all the times of the one that was looked at is refused
    @Test
    void refusesAFileWithTheSameSizeAndTimes() throws IOException {
        Path file = Files.write(tmp.resolve("a.bin"), new byte[] {1, 2, 3});
        FileTime time = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
        Files.getFileAttributeView(file, BasicFileAttributeView.class).setTimes(time, time, time);
        PlainFile seen = PlainFile.inspect(file, KEYS);
        Path other = Files.write(tmp.resolve("b.bin"), new byte[] {4, 5, 6});
        Files.move(file, tmp.resolve("away.bin"));
        Files.move(other, file);
        Files.getFileAttributeView(file, BasicFileAttributeView.class).setTimes(time, time, time);

        // Linux keeps the time of creation itself; there it differs as well
        PlainFile now = PlainFile.inspect(file, KEYS);
        assertEquals(seen.modified(), now.modified());
        assertEquals(seen.size(), now.size());
        assertTrue(assertThrows(FileSystemException.class, () -> openAndClose(seen, file)).getMessage().contains("changed since it was checked"));
    }

    // TODO-CASE a folder above the file that became a link is refused, though the file behind it is the same one
    @Test
    void refusesAnAncestorThatBecameALink() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("folder"));
        Path file = Files.write(folder.resolve("a.bin"), new byte[] {1});
        PlainFile seen = PlainFile.inspect(file, KEYS);
        Path moved = Files.move(folder, tmp.resolve("moved"));
        LinkFixtures.directoryLink(folder, moved);

        assertThrows(IOException.class, () -> openAndClose(seen, file));
        assertThrows(IOException.class, () -> PlainFile.inspect(file, KEYS));
    }

    // TODO-CASE the channel is closed when an Error stops the check of the opened file
    @Test
    void closesTheChannelAfterAnError() throws IOException {
        Path file = Files.write(tmp.resolve("a.bin"), new byte[] {1});
        AssertionError stopped = new AssertionError("stopped");

        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            assertSame(stopped, assertThrows(AssertionError.class, () -> PlainFile.checked(channel, _ -> {
                throw stopped;
            })));
            assertFalse(channel.isOpen());
        }
    }

    // TODO-CASE a folder and a link are no plain file
    @Test
    void refusesFoldersAndLinks() throws IOException {
        Path folder = Files.createDirectory(tmp.resolve("folder"));
        Path link = tmp.resolve("link");
        LinkFixtures.directoryLink(link, folder);

        assertTrue(assertThrows(FileSystemException.class, () -> PlainFile.inspect(folder, KEYS)).getMessage().contains("not a regular file"));
        assertThrows(IOException.class, () -> PlainFile.inspect(link, KEYS));
    }

    private static void openAndClose(PlainFile seen, Path file) throws IOException {
        seen.open(file, KEYS).close();
    }
}
