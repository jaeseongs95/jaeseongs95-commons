// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.PathText.Form;
import io.github.jaeseongs95.commons.test.FileSystemFeatures;

/** Path text written for another platform, read the same on every host: no case here asks the file system or the operating system. */
@VeridgerKind("UNIT")
class PathTextTest {
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0666")
    @CsvSource({
        "C:\\work\\repo\\, c:/work/repo",
        "c:/work//repo/./, c:/work/repo",
        "C:, c:",
        "C:., c:",
        "C:./, c:",
        "C:a/.., c:",
        "\\\\server\\share\\dir\\, //server/share/dir",
        "\\/server/share\\dir, //server/share/dir",
        "/usr//local/bin/.., /usr/local",
        "/, /",
        "a/../../x, ../x",
        "/../x, /x",
        "HTTPS://example.invalid//a//b/, https://example.invalid/a/b",
        "'  C:\\x  ', c:/x",
        "a/.., .",
        "C:\\, c:/",
        "c:/work/.., c:/",
        "\\\\server\\share\\..\\x, //server/share/x",
        "//server/share/a/../.., //server/share",
        "\\\\?\\UNC\\server\\share\\..\\x, //?/UNC/server/share/x"
    })
    void aLocatorHasOneCanonicalFormWhateverPlatformItIsWrittenFor(String text, String canonical) {
        assertEquals(canonical, PathText.canonicalLocator(text));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0667")
    @CsvSource({
        "https://example.invalid/a, URI, true",
        "file:///tmp/x, URI, true",
        "C:/x, DRIVE_ABSOLUTE, true",
        "c:\\x, DRIVE_ABSOLUTE, true",
        "c://x, DRIVE_ABSOLUTE, true",
        "C:, DRIVE_RELATIVE, false",
        "C:x, DRIVE_RELATIVE, false",
        "\\\\server\\share, UNC, true",
        "\\/server/share, UNC, true",
        "\\\\?\\C:\\x, UNC, true",
        "/usr/bin, POSIX_ABSOLUTE, true",
        "\\usr\\bin, POSIX_ABSOLUTE, true",
        "src/main, RELATIVE, false",
        "src:x/y, RELATIVE, false",
        "'', RELATIVE, false"
    })
    void theSyntaxOfATextIsReadFromTheTextAloneAndAnswersTheSameOnEveryHost(String text, Form form, boolean absolute) {
        assertEquals(form, PathText.classify(text));
        assertEquals(absolute, PathText.isAbsolute(text));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0668")
    void aBackslashIsASeparatorOfAnotherPlatformAndASlashedScopeReadsItAsOne() {
        assertTrue(PathText.hasBackslash("a\\b"));
        assertFalse(PathText.hasBackslash("a/b"));
        assertEquals("src/main/", PathText.slashed("src\\main\\"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0669")
    void theComponentsOfAPortablePathKeepTheEmptyOnesThatPathWouldDrop() {
        assertEquals(List.of("a", "b", "c"), PathText.components("a/b/c"));
        assertEquals(List.of("a", "", "b"), PathText.components("a//b"));
        assertEquals(List.of("a", ""), PathText.components("a/"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0670")
    void twoPathsOverlapWhenTheSameOrOneLiesUnderTheOtherOnWholeComponents() {
        assertTrue(PathText.overlaps("src", "src"));
        assertTrue(PathText.overlaps("src/main", "src"));
        assertTrue(PathText.overlaps("src", "src/main"));
        assertFalse(PathText.overlaps("src", "srcx"));
        assertFalse(PathText.overlaps("src/a", "src/b"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0671")
    void overlapsHandlesRootAndSpecialPathBoundaries() {
        assertTrue(PathText.overlaps(".", "."));
        assertTrue(PathText.overlaps(".", "src"));
        assertTrue(PathText.overlaps("src/main", "."));
        assertTrue(PathText.overlaps(".", "..hidden"));
        assertFalse(PathText.overlaps(".", ".."));
        assertFalse(PathText.overlaps(".", "../a"));
        assertFalse(PathText.overlaps(".", ""));
        assertFalse(PathText.overlaps(".", "/"));
        assertFalse(PathText.overlaps(".", "/a"));
        assertFalse(PathText.overlaps(".", "C:/"));
        assertFalse(PathText.overlaps(".", "C:/a"));
        assertFalse(PathText.overlaps(".", "C:"));
        assertFalse(PathText.overlaps(".", "//server/share"));

        assertTrue(PathText.overlaps("/", "/"));
        assertTrue(PathText.overlaps("/", "/a"));
        assertTrue(PathText.overlaps("/a/b", "/"));
        assertFalse(PathText.overlaps("/", "//server/share"));
        assertFalse(PathText.overlaps("/", "//server/share/"));
        assertFalse(PathText.overlaps("/", "a"));
        assertFalse(PathText.overlaps("/", ""));

        assertTrue(PathText.overlaps("C:/", "C:/"));
        assertTrue(PathText.overlaps("C:/", "C:/work"));
        assertTrue(PathText.overlaps("C:/work/a", "C:/"));
        assertFalse(PathText.overlaps("C:/", "D:/work"));
        assertFalse(PathText.overlaps("C:/", "C:"));
        assertFalse(PathText.overlaps("C:", "C:/"));
        assertFalse(PathText.overlaps("C:", "C:/work"));
        assertTrue(PathText.overlaps("C:", "C:"));

        assertTrue(PathText.overlaps("//server/share/", "//server/share/file.txt"));
        assertTrue(PathText.overlaps("//server/share/file.txt", "//server/share/"));
        assertTrue(PathText.overlaps("//server/share/", "//server/share"));
        assertTrue(PathText.overlaps("//server/share", "//server/share/file.txt"));
        assertFalse(PathText.overlaps("//server/share/", "//server/share2/file.txt"));
        assertFalse(PathText.overlaps("//server/share", "//server/share2"));

        assertTrue(PathText.overlaps("", ""));
        assertFalse(PathText.overlaps("", "a"));
        assertFalse(PathText.overlaps("", "/a"));
        assertTrue(PathText.overlaps("..", "../a"));
        assertFalse(PathText.overlaps("..", "..a"));

        assertThrows(NullPointerException.class, () -> PathText.overlaps(nullValue(), "a"));
        assertThrows(NullPointerException.class, () -> PathText.overlaps("a", nullValue()));
    }

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0672")
    void aboveAndAncestorsExtractParentPrefixes() {
        assertEquals(Optional.of("a/b"), PathText.above("a/b/c"));
        assertEquals(Optional.of("a"), PathText.above("a/b"));
        assertEquals(Optional.of(""), PathText.above("/a"));
        assertEquals(Optional.empty(), PathText.above("a"));
        assertEquals(Optional.empty(), PathText.above(""));

        assertEquals(List.of("a", "a/b"), PathText.ancestors("a/b/c"));
        assertEquals(List.of("a"), PathText.ancestors("a/b"));
        assertEquals(List.of(), PathText.ancestors("a"));
        assertEquals(List.of(), PathText.ancestors(""));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0673")
    void aPathOfThisFileSystemIsWrittenWithSlashesFromItsNamesAndItsRoot(@TempDir Path directory) {
        Path absolute = directory.toAbsolutePath().normalize().resolve("a").resolve("B c");
        String text = PathText.slashed(absolute);
        assertFalse(PathText.hasBackslash(text), text);
        assertTrue(text.endsWith("/a/B c"), text);
        String root = PathText.slashed(absolute.getRoot());
        assertTrue(root.endsWith("/"), root);
        assertFalse(root.endsWith("//"), root);
        assertFalse(PathText.hasBackslash(root), root);
        assertTrue(text.startsWith(root.substring(0, root.length() - 1) + "/"), text);
        assertEquals("a/B c", PathText.slashed(Path.of("a", "B c")));
        assertEquals("a", PathText.slashed(Path.of("a")));
    }

    /** Drive and share roots, on a file system that has them: the JDK takes {@code C:\\} for a root only there. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0674")
    void theRootOfADriveOrAShareKeepsItsSlash() {
        Path drive = Path.of("C:\\");
        Assumptions.assumeTrue(drive.getRoot() != null, "this file system has no drives or shares");
        assertEquals("C:/", PathText.slashed(drive));
        assertEquals("//server/share/", PathText.slashed(Path.of("\\\\server\\share\\")));
        assertEquals("//server/share/first.txt", PathText.slashed(Path.of("\\\\server\\share\\first.txt")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0675")
    void aPathAWindowsMachineSpelledWithBackslashesIsReadAsTheSlashedTextOfThatPath() {
        assertEquals("C:/work/a.txt", PathText.fromWindowsSpelling("C:\\work\\a.txt"));
        assertEquals("c:/", PathText.fromWindowsSpelling("c:\\"));
        assertEquals("//server/share/dir/f", PathText.fromWindowsSpelling("\\\\server\\share\\dir\\f"));
        assertEquals("//server/share/", PathText.fromWindowsSpelling("\\\\server\\share\\"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0676")
    void aTextThatIsNotAWindowsSpellingIsNeverChanged() {
        // the text of a Unix machine: a backslash there is a letter of a name
        assertEquals("/work/a\\b", PathText.fromWindowsSpelling("/work/a\\b"));
        assertEquals("/work/a.txt", PathText.fromWindowsSpelling("/work/a.txt"));
        // already the slashed text
        assertEquals("C:/work/a.txt", PathText.fromWindowsSpelling("C:/work/a.txt"));
        assertEquals("//server/share/x", PathText.fromWindowsSpelling("//server/share/x"));
        // a relative text or a drive-relative one is no absolute path
        assertEquals("a\\b", PathText.fromWindowsSpelling("a\\b"));
        assertEquals("C:a\\b", PathText.fromWindowsSpelling("C:a\\b"));
        assertEquals("", PathText.fromWindowsSpelling(""));
    }

    /** What the machine spells for a path of its own, read back: on Windows the backslash spelling, elsewhere the slashed text itself. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0677")
    void theSlashedTextOfAPathIsWhatTheMachinesOwnSpellingReadsAs(@TempDir Path directory) {
        Path absolute = directory.toAbsolutePath().normalize().resolve("a").resolve("B c");
        for (Path path : List.of(absolute, absolute.getRoot())) {
            String expected = path.toString().replace(path.getFileSystem().getSeparator(), "/");
            assertEquals(expected, PathText.slashed(path));
            assertEquals(expected, PathText.fromWindowsSpelling(path.toString()));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0678")
    void aPathOfThisMachineHasNoNetworkRoot(@TempDir Path temp) {
        assertFalse(PathText.hasNetworkRoot(Path.of("relative", "dir")));
        assertFalse(PathText.hasNetworkRoot(temp));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0679")
    void lineTerminatorsDoNotBypassClassificationOverlapOrNormalization() {
        for (String sep : List.of("\n", "\r", "\u0085", "\u2028", "\u2029")) {
            String winAbs = "C:/Windows" + sep + "x";
            assertEquals(Form.DRIVE_ABSOLUTE, PathText.classify(winAbs));
            assertTrue(PathText.isAbsolute(winAbs));
            assertFalse(PathText.overlaps(".", winAbs));
            assertEquals("c:/etc/passwd" + sep + "x", PathText.canonicalLocator("C:/../../etc/passwd" + sep + "x"));

            String uri = "file://evil/share" + sep + "x";
            assertEquals(Form.URI, PathText.classify(uri));
            assertTrue(PathText.isAbsolute(uri));
            assertEquals("file://evil/share" + sep + "x", PathText.canonicalLocator(uri));

            // Trailing ASCII whitespace (\n, \r) is removed by trim(); Unicode line terminators survive trim() and must not trigger '$'.
            String expectedTrailing = ("\n".equals(sep) || "\r".equals(sep)) ? "file://evil/share" : "file://evil/share/" + sep;
            assertEquals(expectedTrailing, PathText.canonicalLocator("file://evil/share/" + sep));
            assertEquals("file://evil/share/" + sep + "x", PathText.canonicalLocator("file://evil/share/" + sep + "x"));
        }
        assertEquals("//?/UNC\u2028/a/b", PathText.canonicalLocator("//?/UNC\u2028/a/b"));
        assertFalse(PathText.overlaps(".", "\n../secret"));
        assertFalse(PathText.overlaps(".", "\r\n.."));
        assertFalse(PathText.overlaps(".", " ../x"));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0680")
    @ValueSource(strings = {"//server/share/dir", "\\\\server\\share\\dir"})
    @EnabledIf(value = FileSystemFeatures.SHARES, disabledReason = "the case is about network shares")
    void aShareIsANetworkRootWhereTheFileSystemReadsOne(String text) {
        assertTrue(PathText.hasNetworkRoot(Path.of(text)));
    }

    /** There the first is the folder {@code /server/share/dir} and the second one relative name. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0681")
    @ValueSource(strings = {"//server/share/dir", "\\\\server\\share\\dir"})
    @DisabledIf(value = FileSystemFeatures.SHARES, disabledReason = "the case needs a file system with no shares")
    void theSameTextIsNoNetworkRootWhereTheFileSystemHasNoShares(String text) {
        assertFalse(PathText.hasNetworkRoot(Path.of(text)));
    }
}
