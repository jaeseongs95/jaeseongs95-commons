// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.PatternSyntaxException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PortableGlobTest {
    private static boolean matches(String glob, String path) {
        return PortableGlob.compile(glob).matches(path);
    }

    @ParameterizedTest
    @CsvSource({
        "*.java, App.java, true",
        "*.java, src/App.java, false",
        "src/*.java, src/App.java, true",
        "src/*.java, src/main/App.java, false",
        "src/**, src/main/App.java, true",
        "**/*.java, src/main/App.java, true",
        "**.java, App.java, true",
        "**.java, src/App.java, true",
        "a/**/z, a/b/c/z, true",
        "a/**/z, a/z, false",
        "*, name, true",
        "*, a/b, false",
        "*, '', true"
    })
    void aStarStaysInsideOneNameAndTwoStarsCrossNames(String glob, String path, boolean matches) {
        assertEquals(matches, matches(glob, path));
    }

    @Test
    void aQuestionMarkIsOneCharacterOfOneName() {
        assertTrue(matches("a?c", "abc"));
        assertFalse(matches("a?c", "a/c"));
        assertFalse(matches("a?c", "ac"));
        assertTrue(matches("??", "가나"));
    }

    @Test
    void classesAndGroupsFollowTheJdkGlobSyntax() {
        assertTrue(matches("[abc].txt", "b.txt"));
        assertFalse(matches("[abc].txt", "d.txt"));
        assertTrue(matches("[a-c].txt", "c.txt"));
        assertTrue(matches("[!a-c].txt", "d.txt"));
        assertFalse(matches("[!a-c].txt", "a.txt"));
        assertTrue(matches("[^a].txt", "^.txt"));
        assertFalse(matches("[a-z]", "/"));
        assertTrue(matches("{a,b}/*.md", "b/x.md"));
        assertFalse(matches("{a,b}/*.md", "c/x.md"));
        assertTrue(matches("*.{java,kt}", "A.kt"));
        assertTrue(matches("a{b,c}d", "acd"));
    }

    @Test
    void aBackslashEscapesTheNextCharacterAndIsNeverASeparator() {
        assertTrue(matches("a\\*b", "a*b"));
        assertFalse(matches("a\\*b", "aXb"));
        assertTrue(matches("a\\\\b", "a\\b"));
        assertFalse(matches("a\\\\b", "a/b"));
        // text of another platform has to be converted first; here the backslash of a path is a letter
        assertFalse(matches("src/*.java", "src\\App.java"));
        assertTrue(matches(PathText.slashed("src\\*.java"), "src/App.java"));
    }

    @Test
    void literalCharactersThatARegularExpressionWouldReadAreLiteral() {
        assertTrue(matches("a.b", "a.b"));
        assertFalse(matches("a.b", "aXb"));
        assertTrue(matches("a+b(c)$^|", "a+b(c)$^|"));
        assertTrue(matches("a}b", "a}b"));
        assertTrue(matches("a,b", "a,b"));
        assertTrue(matches("[a]b", "ab"));
    }

    @Test
    void theCaseOfTheMatchIsTheCallersChoiceNotThePlatforms() {
        assertFalse(matches("src/*.java", "SRC/app.JAVA"));
        assertTrue(PortableGlob.compile("src/*.java", true).matches("SRC/app.JAVA"));
        assertTrue(PortableGlob.compile("src/*.java", true).ignoresCase());
        assertFalse(PortableGlob.compile("src/*.java").ignoresCase());
        assertTrue(PortableGlob.compile("src/*.java").matches(PortablePath.parse("src/App.java").text()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a\\", "[abc", "{a,b", "{a,{b}}", "[a/b]", "[.-/]", "[/-/]", "[z-a]", "[a-", "[]", "[!]", "[]]", "[!]]"})
    void aMalformedGlobIsRefusedLikeTheJdkDoes(String glob) {
        assertThrows(PatternSyntaxException.class, () -> PortableGlob.compile(glob));
    }

    @Test
    void rangeSpanningSlashNeverMatchesSlash() {
        assertTrue(matches("[.-0]", "."));
        assertTrue(matches("[.-0]", "0"));
        assertFalse(matches("[.-0]", "/"));
    }

    @Test
    void rangeEndMetacharactersAreEscapedInsteadOfCorruptingTheClass() {
        assertTrue(matches("[A-\\]", "A"));
        assertTrue(matches("[A-\\]", "["));
        assertTrue(matches("[A-\\]", "\\"));
        assertFalse(matches("[A-\\]", "a"));

        assertTrue(matches("[A-[]", "A"));
        assertTrue(matches("[A-[]", "Z"));
        assertTrue(matches("[A-[]", "["));
        assertFalse(matches("[A-[]", "\\"));

        assertTrue(matches("[$-&&]", "$"));
        assertTrue(matches("[$-&&]", "%"));
        assertTrue(matches("[$-&&]", "&"));
        assertFalse(matches("[$-&&]", "'"));
    }

    @Test
    void aLoneClosingBraceAndADashThatStartsAClassAreLetters() {
        assertTrue(matches("}", "}"));
        assertTrue(matches("[-]x", "-x"));
    }

    /** The machine's own matcher is asked with globs that have no backslash: that is a separator to it on Windows. No pair differs by case only, which it folds there. */
    @Test
    void aGlobWithoutABackslashAnswersAsTheMachinesOwnMatcherDoes() {
        List<String> globs = List.of("*.java", "src/**", "**/*.java", "a?c", "[a-c]x", "{a,b}/c", "**.md", "a/**/z", "*");
        List<String> paths = List.of("A.java", "src/a/B.java", "abc", "ax", "b/c", "x.md", "a/q/z", "zzz", "bq", "a/z");
        assertAll(globs.stream().flatMap(glob -> paths.stream().map(path -> () -> assertEquals(
                FileSystems.getDefault().getPathMatcher("glob:" + glob).matches(Path.of(path)), matches(glob, path), glob + " vs " + path))));
    }

    @Test
    void belowRejectsNullInvalidPrefixesAndMatchesNestedPaths() {
        assertThrows(NullPointerException.class, () -> PortableGlob.below(null));
        for (String bad : List.of("", ".", "..", "/src", "src/", "src//main", "./src", "src/.", "src/../other",
                "\\.", "\\.\\.", "\\/src", "src\\/", "src/\\/", "{,src}", "{.,src}", "{..,src}", "a/{.,b}", "a/{,b}")) {
            assertThrows(IllegalArgumentException.class, () -> PortableGlob.below(bad), bad);
        }
        assertThrows(PatternSyntaxException.class, () -> PortableGlob.below("\\"));
        assertThrows(PatternSyntaxException.class, () -> PortableGlob.below("a\\"));
        PortableGlob below = PortableGlob.below("src");
        assertTrue(below.matches("src/App.java"));
        assertTrue(below.matches("src/a/b/App.java"));
        assertFalse(below.matches("other/App.java"));
        assertFalse(below.equals(null));
    }

    @Test
    void surrogatePairsUnicodeFoldingAndNulClassBehaveCorrectly() {
        assertTrue(PortableGlob.compile("?").matches("😀"));
        assertFalse(PortableGlob.compile("??").matches("😀"));
        assertTrue(PortableGlob.compile("[😀]").matches("😀"));
        assertTrue(PortableGlob.compile("[😀-😁]").matches("😀"));
        assertFalse(PortableGlob.compile("[😀]").matches("a"));

        assertTrue(PortableGlob.compile("[\u03C2]", true).matches("\u03C3"));
        assertTrue(PortableGlob.compile("[\u212A]", true).matches("k"));
        assertTrue(PortableGlob.compile("[\\0-\\0]".replace("\\0", "\0")).matches("\0"));
    }

    @Test
    void lineTerminatorsMatchConsistentlyAcrossWildcardsAndDoubleStars() {
        for (String terminator : List.of("\n", "\r", "\u0085", "\u2028", "\u2029")) {
            String nested = "secrets/key" + terminator + ".txt";
            assertTrue(PortableGlob.compile("**").matches(nested), terminator);
            assertTrue(PortableGlob.below("secrets").matches(nested), terminator);
            assertTrue(PortableGlob.compile("secrets/*").matches(nested), terminator);
            assertTrue(PortableGlob.compile("a?b").matches("a" + terminator + "b"), terminator);
        }
    }

    @Test
    void repeatedWildcardsCompleteInPolynomialTime() {
        String repeatedStar = "*a".repeat(17) + "*b";
        String input = "a".repeat(26) + "c";
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            assertFalse(PortableGlob.compile(repeatedStar).matches(input));
            assertFalse(PortableGlob.compile("**/".repeat(20) + "z").matches("a/".repeat(40) + "y"));
        }, "Expected fast Thompson NFA match");
    }
}
