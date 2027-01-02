// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class FileNamesTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0632")
    void theStrictRuleRefusesWhatSomeFileSystemOfTheThreeRefusesAndNothingElse() {
        for (String name : List.of("a", "A.txt", "file name", "a.b", "a-b_c", ".hidden", "..x", "x..y", "é", "가나", "a#b", "a$", "CONIN", "COM10", "LPT", "console", "aux1")) {
            assertEquals(Optional.of(List.of(name)), FileNames.strictPortableNames(name), name);
        }
        for (String name : List.of("", ".", "..", "a/b", "a\\b", "a:b", "C:", "a<b", "a>b", "a\"b", "a|b", "a?b", "a*b", "a\u0000b", "a\nb", "a\tb", "a\u007fb", "a.", "a ", "a..", "nul", "NUL", "Nul.txt", "aux.", "COM1", "com¹", "LPT9.log", "con ", "CONIN$", "conout$")) {
            // "a/b" is two names, so it is not the one name "a/b"; every other case is no strict path at all
            if ("a/b".equals(name)) {
                assertEquals(Optional.of(List.of("a", "b")), FileNames.strictPortableNames(name));
            } else {
                assertEquals(Optional.empty(), FileNames.strictPortableNames(name), name);
            }
        }
        assertEquals(Optional.empty(), FileNames.strictPortableNames(null));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0633")
    void aStrictPortableRelativePathIsReadByTheSlashAndEveryPartIsAStrictName() {
        assertEquals(Optional.of(List.of("a", "b", "c.txt")), FileNames.strictPortableNames("a/b/c.txt"));
        assertEquals(Optional.of(List.of("a")), FileNames.strictPortableNames("a"));
        for (String bad : List.of("", "/a", "a/", "a//b", "./a", "a/./b", "a/../b", "..", "a\\b", "C:/a", "a/b:c", "a/nul", "a/NUL.txt", "a/b.", "a/b ", "a/\u0001", "a/b\u007f", "a/com1/b")) {
            assertEquals(Optional.empty(), FileNames.strictPortableNames(bad), bad);
            assertFalse(FileNames.isStrictPortableRelative(bad), bad);
        }
        assertTrue(FileNames.isStrictPortableRelative("src/main/App.java"));
        assertFalse(FileNames.isStrictPortableRelative(null));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0634")
    void aStrictPortableRelativePathHasAtMost4096Characters() {
        assertTrue(FileNames.isStrictPortableRelative("a".repeat(4096)));
        assertFalse(FileNames.isStrictPortableRelative("a".repeat(4097)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0635")
    void theFileSystemOfThisMachineAnswersWhetherItTakesAName(@TempDir Path directory) throws Exception {
        for (String name : List.of("plain", "with space", "dots.in.name", ".hidden", "a-b_c")) {
            assertTrue(FileNames.acceptedByFileSystem(name), name);
            // the answer is the file system's: a name it takes can be made
            Path made = Files.createFile(directory.resolve(name));
            assertEquals(name, made.getFileName().toString());
        }
        for (String name : List.of("", ".", "..", "a/b", "a\u0000b")) {
            assertFalse(FileNames.acceptedByFileSystem(name), name);
        }
        assertFalse(FileNames.acceptedByFileSystem(null));
    }

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0033")
    void acceptedByFileSystemRejectsNullFileSystem() {
        assertThrows(NullPointerException.class, () -> FileNames.acceptedByFileSystem(nullValue(), "plain"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0636")
    void aNameOutsideAsciiIsTakenWhereTheMachineCanMakeIt(@TempDir Path directory) throws Exception {
        String name = "가나다";
        io.github.jaeseongs95.commons.test.MakeableNames.assumeMakeable(name);
        assertTrue(FileNames.acceptedByFileSystem(name));
        assertEquals(name, Files.createFile(directory.resolve(name)).getFileName().toString());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0637")
    void aNameThatIsAReservedWin32NameIsNotRefusedByAFileSystemThatTakesIt(@TempDir Path directory) throws Exception {
        // A zip file system is the file system of this test, and it takes the names that Win32 reserves: the user's folder is not refused on a rule of another platform.
        Path zip = directory.resolve("names.zip");
        try (FileSystem fileSystem = FileSystems.newFileSystem(URI.create("jar:" + zip.toUri()), Map.of("create", "true"))) {
            for (String name : List.of("aux", "nul", "con", "a:b", "trailing.", "trailing ")) {
                assertTrue(FileNames.acceptedByFileSystem(fileSystem, name), name);
            }
            for (String name : List.of("", "a/b", ".", "..")) {
                assertFalse(FileNames.acceptedByFileSystem(fileSystem, name), name);
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0638")
    void everyReservedDeviceNameOfWin32IsRecognizedInEitherCase() {
        List<String> names = new ArrayList<>(List.of("CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$", "CLOCK$"));
        for (String port : List.of("COM", "LPT")) {
            for (String number : List.of("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "¹", "²", "³")) {
                names.add(port + number);
            }
        }
        for (String name : names) {
            assertTrue(FileNames.isReservedDeviceName(name), name);
            assertTrue(FileNames.isReservedDeviceName(name.toLowerCase(Locale.ROOT)), name);
            assertTrue(FileNames.isReservedSegment(name), name);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0639")
    void aSegmentIsReservedByTheTextBeforeItsFirstDotWithoutTheSpacesBehindIt() {
        for (String segment : List.of("nul.", "nul.tar.gz", "nul  ", "COM3 .x")) {
            assertTrue(FileNames.isReservedSegment(segment), segment);
        }
        assertFalse(FileNames.isReservedSegment("a.nul"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0640")
    void aDeviceNameWithAnExtensionIsAReservedSegmentButNotABareDeviceName() {
        assertFalse(FileNames.isReservedDeviceName(null));
        assertFalse(FileNames.isReservedDeviceName(""));
        assertFalse(FileNames.isReservedSegment(null));
        assertFalse(FileNames.isReservedSegment(""));

        for (String withExt : List.of("nul.txt", "COM¹.txt", "CONIN$.log", "lpt0.out")) {
            assertFalse(FileNames.isReservedDeviceName(withExt), withExt);
            assertTrue(FileNames.isReservedSegment(withExt), withExt);
        }

        // The names next to a reserved one are not reserved.
        for (String ordinary : List.of(
                "COM10", "LPT10", "COM", "LPT", "COMA", "COM⁴", "COM¹¹",
                "CONIN", "CONOUT", "CONIN$X", "CONFIG$", ".CON", "NULX", "XNUL")) {
            assertFalse(FileNames.isReservedDeviceName(ordinary), ordinary);
            assertFalse(FileNames.isReservedSegment(ordinary), ordinary);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0275")
    void aStreamOfADeviceAndInvisibleCharactersAreRefused() {
        assertTrue(FileNames.isReservedSegment("nul:stream"));
        assertTrue(FileNames.isReservedSegment("clock$.txt"));
        for (String name : List.of("a\u0080b", "a\u0085b", "a\u009fb", "report\u202Etxt.exe", "\u2066a", "a\u200f", "\u061ca", "nul:x", "CLOCK$")) {
            assertEquals(Optional.empty(), FileNames.strictPortableNames(name), name);
        }
        assertEquals(Optional.of(List.of("a\u00a0b")), FileNames.strictPortableNames("a\u00a0b"));
    }

    // TODO-CASE A name with the dotless i (U+0131) where a device name has an I is an ordinary name.
    @Test
    void theDotlessIIsNotTheLetterOfADeviceName() {
        for (String name : List.of("conın$", "CONıN$")) {
            assertFalse(FileNames.isReservedDeviceName(name), name);
            assertFalse(FileNames.isReservedSegment(name + ".txt"), name);
        }
        assertTrue(FileNames.isReservedDeviceName("conin$"));
    }
}
