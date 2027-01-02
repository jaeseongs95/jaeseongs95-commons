// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.PatternSyntaxException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class PortableGlobTest {
    // Signs that look like other letters, so they are named instead of written.
    private static final String KELVIN = Character.toString(0x212A);
    private static final String ANGSTROM = Character.toString(0x212B);
    private static final String OHM = Character.toString(0x2126);

    private static boolean matches(String glob, String path) {
        return PortableGlob.compile(glob).matches(path);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0709")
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
    @VeridgerCase("CF-TC-UNIT-0710")
    void aQuestionMarkIsOneCharacterOfOneName() {
        assertTrue(matches("a?c", "abc"));
        assertFalse(matches("a?c", "a/c"));
        assertFalse(matches("a?c", "ac"));
        assertTrue(matches("??", "가나"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0711")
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
    @VeridgerCase("CF-TC-UNIT-0712")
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
    @VeridgerCase("CF-TC-UNIT-0713")
    void literalCharactersThatARegularExpressionWouldReadAreLiteral() {
        assertTrue(matches("a.b", "a.b"));
        assertFalse(matches("a.b", "aXb"));
        assertTrue(matches("a+b(c)$^|", "a+b(c)$^|"));
        assertTrue(matches("a}b", "a}b"));
        assertTrue(matches("a,b", "a,b"));
        assertTrue(matches("[a]b", "ab"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0714")
    void theCaseOfTheMatchIsTheCallersChoiceNotThePlatforms() {
        assertFalse(matches("src/*.java", "SRC/app.JAVA"));
        assertTrue(PortableGlob.compile("src/*.java", true).matches("SRC/app.JAVA"));
        assertTrue(PortableGlob.compile("src/*.java", true).ignoresCase());
        assertFalse(PortableGlob.compile("src/*.java").ignoresCase());
        assertTrue(PortableGlob.compile("src/*.java").matches(PortablePath.parse("src/App.java").text()));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0715")
    @ValueSource(strings = {"a\\", "[abc", "{a,b", "{a,{b}}", "[a/b]", "[.-/]", "[/-/]", "[z-a]", "[a-", "[]", "[!]", "[]]", "[!]]"})
    void aMalformedGlobIsRefusedLikeTheJdkDoes(String glob) {
        assertThrows(PatternSyntaxException.class, () -> PortableGlob.compile(glob));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0716")
    void rangeSpanningSlashNeverMatchesSlash() {
        assertTrue(matches("[.-0]", "."));
        assertTrue(matches("[.-0]", "0"));
        assertFalse(matches("[.-0]", "/"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0717")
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
    @VeridgerCase("CF-TC-UNIT-0718")
    void aLoneClosingBraceAndADashThatStartsAClassAreLetters() {
        assertTrue(matches("}", "}"));
        assertTrue(matches("[-]x", "-x"));
    }

    /** The machine's own matcher is asked with globs that have no backslash: that is a separator to it on Windows. No pair differs by case only, which it folds there. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0719")
    void aGlobWithoutABackslashAnswersAsTheMachinesOwnMatcherDoes() {
        List<String> globs = List.of("*.java", "src/**", "**/*.java", "a?c", "[a-c]x", "{a,b}/c", "**.md", "a/**/z", "*");
        List<String> paths = List.of("A.java", "src/a/B.java", "abc", "ax", "b/c", "x.md", "a/q/z", "zzz", "bq", "a/z");
        assertAll(globs.stream().flatMap(glob -> paths.stream().map(path -> () -> assertEquals(
                FileSystems.getDefault().getPathMatcher("glob:" + glob).matches(Path.of(path)), matches(glob, path), glob + " vs " + path))));
    }

    /** Whether the paths of the host take two names that differ in case only for one. */
    private static final boolean ONE_CASE = Objects.equals(Path.of("a"), Path.of("A"));

    private static final List<Path> HOST_PATHS = List.of(Path.of("a.xml"), Path.of("A.XML"), Path.of("b1.xml"), Path.of("b-.xml"), Path.of("^1.xml"),
            Path.of("build", "a.xml"), Path.of("build", "deep", "b1.xml"), Path.of("build", "a.txt"), Path.of("a,b}.xml"), Path.of("\uD83D\uDE00.xml"));

    /** The names of a path without its root, as a glob over portable paths is held against them. */
    private static String portable(Path path) {
        return PathText.slashed(path.toString());
    }

    // TODO-CASE The globs that a person gives a command match the paths that the matcher of the host matches.
    @ParameterizedTest
    @ValueSource(strings = {"*.xml", "**.xml", "**/*.xml", "**", "*", "?.xml", "a?xml", "[ab].xml", "[a-b]1.xml", "[!a-b]?.xml",
            "[^1]1.xml", "[b][-1].xml", "[b][1-].xml", "{a,b1}.xml", "build/{a.*,deep/**}", "{,build/}a.xml", "build/*",
            "build/**/b?.xml", "***.xml", "a,b}.xml", "a.xml", "build", "B1.XML", "[A-B]1.xml"})
    void aCommandGlobAnswersAsTheHostDoes(String glob) {
        var host = FileSystems.getDefault().getPathMatcher("glob:" + glob);
        PortableGlob own = PortableGlob.compile(glob, ONE_CASE);

        assertAll(HOST_PATHS.stream().map(path -> () -> assertEquals(host.matches(path), own.matches(portable(path)), glob + " on " + path)));
    }

    // TODO-CASE A set or a group that is not whole is refused with the glob as it was given.
    @ParameterizedTest
    @ValueSource(strings = {"[unclosed", "[", "[]", "[b-a]", "[a/b]", "{a,b", "{a,{b,c}}", "[a-b-c]", "[a-b-]", "[--a]", "[!--]"})
    void aBrokenSetOrGroupIsRefused(String glob) {
        assertEquals(glob, assertThrows(PatternSyntaxException.class, () -> PortableGlob.compile(glob)).getPattern());
    }

    // TODO-CASE Many wildcards and a very long set are answered on long paths.
    @Test
    void longGlobsAreAnswered() {
        // A matcher that backtracks over these would try more ways than it can finish: that the calls return is the judgment.
        assertFalse(PortableGlob.compile("**/".repeat(40) + "b").matches("a/".repeat(40) + "a".repeat(40) + "c"));
        assertFalse(PortableGlob.compile("*a".repeat(40) + "b").matches("a/".repeat(40) + "a".repeat(40) + "c"));
        assertFalse(PortableGlob.compile("{a,aa}".repeat(40) + "b").matches("a/".repeat(40) + "a".repeat(40) + "c"));
        assertFalse(PortableGlob.compile("**/".repeat(2000) + "b").matches("a/".repeat(2000) + "a".repeat(2000) + "c"));
        PortableGlob longSet = PortableGlob.compile("[" + "b".repeat(100_000) + "c-d].xml");
        assertTrue(longSet.matches("d.xml"));
        assertFalse(longSet.matches("a.xml"));
    }

    // TODO-CASE An empty alternative lets a glob say whole folders, none included, with the groups it has.
    @ParameterizedTest
    @CsvSource({
        "'{,**/}src/test{,/**}', src/test/java/ATest.java, true",
        "'{,**/}src/test{,/**}', app/core/src/test/java/ATest.java, true",
        "'{,**/}src/test{,/**}', app/src/testing/ATest.java, false",
        "'{,**/}x', x, true",
        "'{,**/}x', a/b/x, true",
        "'{,**/}x', ax, false",
        "'a/{,**/}b', a/b, true",
        "'a/{,**/}b', a/x/y/b, true",
        "'a/{,**/}b', a/xb, false",
        "'front/{,**/}cart.?s', front/a/b/cart.ts, true",
        "'front/{,**/}cart.?s', front/a/b/cart.mts, false",
        "'front/ui{,/**}', front/ui/cart.test.js, true",
        "'front/ui{,/**}', front/ui, true",
        "'front/ui{,/**}', front/uix, false",
        "'FRONT{,/**}', front/cart.test.js, false",
        "'front/*.test.js', front/shop/cart.test.js, false",
        "'**', a.test.js, true",
        "'a{b,}c', ac, true"
    })
    void anEmptyAlternativeStandsForNothing(String glob, String path, boolean matches) {
        assertEquals(matches, matches(glob, path));
    }

    // TODO-CASE Many optional whole folders in a row are answered on a long path.
    @ParameterizedTest
    @ValueSource(ints = {40, 2000})
    void manyOptionalFoldersAreAnswered(int times) {
        PortableGlob glob = PortableGlob.compile("{,**/}".repeat(times) + "b");

        assertFalse(glob.matches("a/".repeat(times) + "c"));
        assertTrue(glob.matches("a/".repeat(times) + "b"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0720")
    void belowRejectsNullInvalidPrefixesAndMatchesNestedPaths() {
        assertThrows(NullPointerException.class, () -> PortableGlob.below(nullValue()));
        for (String bad : List.of("", ".", "..", "/src", "src/", "src//main", "./src", "src/.", "src/../other",
                "\\.", "\\.\\.", "\\/src", "src\\/", "src/\\/", "{,src}", "{.,src}", "{..,src}", "a/{.,b}", "a/{,b}",
                "[.]", "[.-.]", "[.][.]", "a/[.][.]", "a/{[.],b}", "a/{[.],b}[.]", "a{,b}", "{a,}", "a{/,b}/c",
                "{/a,b}", "{a/,b}", "{}", "{a,,b}")) {
            assertThrows(IllegalArgumentException.class, () -> PortableGlob.below(bad), bad);
        }
        assertThrows(PatternSyntaxException.class, () -> PortableGlob.below("\\"));
        assertThrows(PatternSyntaxException.class, () -> PortableGlob.below("a\\"));
        assertTrue(PortableGlob.below("a{/,b}c").matches("a/c/file.txt"));
        assertTrue(PortableGlob.below("a/..{.,b}").matches("a/.../file.txt"));
        assertTrue(PortableGlob.below("src/*").matches("src/main/App.java"));
        PortableGlob below = PortableGlob.below("src");
        assertTrue(below.matches("src/App.java"));
        assertTrue(below.matches("src/a/b/App.java"));
        assertFalse(below.matches("other/App.java"));
        boolean equalsNothing = below.equals(nullValue());
        assertFalse(equalsNothing);

        // Expanding these alternatives one combination at a time would never end: that the calls return is the judgment.
        assertTrue(PortableGlob.below("{a,b}".repeat(100)).matches("a".repeat(100) + "/x"));
        assertTrue(PortableGlob.below("{a,b,c,d,e,f,g,h,i,j}".repeat(20)).matches("a".repeat(20) + "/x"));
        assertThrows(IllegalArgumentException.class, () -> PortableGlob.below("{a,b}".repeat(50) + "/[.]"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0721")
    void surrogatePairsUnicodeFoldingAndNulClassBehaveCorrectly() {
        assertTrue(PortableGlob.compile("?").matches("😀"));
        assertFalse(PortableGlob.compile("??").matches("😀"));
        assertTrue(PortableGlob.compile("[😀]").matches("😀"));
        assertTrue(PortableGlob.compile("[😀-😁]").matches("😀"));
        assertFalse(PortableGlob.compile("[😀]").matches("a"));

        assertTrue(PortableGlob.compile("[ς]", true).matches("σ"));
        assertTrue(PortableGlob.compile("[" + KELVIN + "]", true).matches("k"));
        assertTrue(PortableGlob.compile("[K]", true).matches(KELVIN));
        assertTrue(PortableGlob.compile("[J-L]", true).matches(KELVIN));
        assertTrue(PortableGlob.compile("[A-Z]", true).matches(KELVIN));
        assertTrue(PortableGlob.compile("[ß]", true).matches("ẞ"));
        assertTrue(PortableGlob.compile("[Þ-à]", true).matches("ẞ"));
        assertTrue(PortableGlob.compile("[α-γ]", true).matches("ϐ"));
        assertTrue(PortableGlob.compile("[ä-æ]", true).matches(ANGSTROM));
        assertTrue(PortableGlob.compile("[ψ-ϊ]", true).matches(OHM));
        assertTrue(PortableGlob.compile("[\\0-\\0]".replace("\\0", "\0")).matches("\0"));

        // Monotonicity across Unicode case-folding equivalence classes: [x] matches y implies [x-(x+1)] matches y.
        int[] samples = {0x004B, 0x006B, 0x212A, 0x00DF, 0x1E9E, 0x03B2, 0x03D0, 0x00E5, 0x212B, 0x03C9, 0x2126, 0x03C2, 0x03C3, 0x017F, 0x00B5, 0x03BC};
        for (int target : samples) {
            String targetText = new String(Character.toChars(target));
            for (int candidate : samples) {
                if (PortableGlob.compile("[" + new String(Character.toChars(candidate)) + "]", true).matches(targetText)) {
                    String range = "[" + new String(Character.toChars(candidate)) + "-" + new String(Character.toChars(candidate + 1)) + "]";
                    assertTrue(PortableGlob.compile(range, true).matches(targetText), range + " must match U+" + Integer.toHexString(target));
                }
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0722")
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
    @VeridgerCase("CF-TC-UNIT-0723")
    void repeatedWildcardsCompleteInPolynomialTime() {
        String repeatedStar = "*a".repeat(17) + "*b";
        String input = "a".repeat(26) + "c";
        // A matcher that backtracks over these wildcards would try more ways than it can finish: that the calls return is the judgment.
        assertFalse(PortableGlob.compile(repeatedStar).matches(input));
        assertFalse(PortableGlob.compile("**/".repeat(20) + "z").matches("a/".repeat(40) + "y"));
    }

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }
}
