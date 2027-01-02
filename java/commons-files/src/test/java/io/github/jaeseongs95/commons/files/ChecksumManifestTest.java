// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** Reading a {@code SHA256SUMS} list and checking a digest against it. */
@VeridgerKind("UNIT")
class ChecksumManifestTest {
    private static final String DIGEST = "0a".repeat(32);

    /** Lines that are accepted together, after an entry for {@code app-cli.jar}. */
    static final List<String> VALID_LINES = List.of("", "  ", "\t", "#", "# one # two", " \t# \"a\" & b | c > d % e ! \u00e9",
            DIGEST + "  other.jar", DIGEST.toUpperCase(Locale.ROOT) + " *starred.jar", " " + DIGEST + "\ttabs.jar\t",
            DIGEST + "  .con", DIGEST + "  a..b", DIGEST + "  console.jar", DIGEST + "  com10.jar");

    /** Lines of which each one is refused, after an entry for {@code app-cli.jar}. */
    static final List<String> INVALID_LINES = List.of("; comment", "GARBAGE LINE", DIGEST, DIGEST + "  *",
            DIGEST + "  a b", DIGEST + "  * a", DIGEST + "  **a", DIGEST + "  a*b", DIGEST + "*a", DIGEST + "0  a",
            DIGEST.substring(1) + "  a", DIGEST.substring(1) + "g  a", DIGEST + "  ../evil", DIGEST + "  a/b", DIGEST + "  a\\b",
            DIGEST + "  C:a", DIGEST + "  .", DIGEST + "  ..", DIGEST + "  name.", DIGEST + "  CON", DIGEST + "  nul.tar.gz",
            DIGEST + "  Com1.jar", DIGEST + "  *lpt0", DIGEST + "  \u00e9.jar", DIGEST + "  a&b", DIGEST + "  %PATH%",
            DIGEST + "  \"a\"", DIGEST + "  a\u202Eb", DIGEST + "  a\u007Fb", DIGEST + "\u000Ba", DIGEST + "  a\r" + DIGEST + "  b",
            DIGEST + "  app-cli.jar", DIGEST + "  APP-CLI.JAR", DIGEST + "  a\n" + DIGEST + "  a", DIGEST + "  a\n" + DIGEST + "  *A");

    // TODO-CASE A valid checksum list is read into names and lower-case digests with comments and blank lines skipped, and malformed lines are refused.
    @Test
    void readsAValidListAndRefusesMalformedLines() {
        String empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
        String sample = "a".repeat(64);
        String list = "# release v1\n\n   \n" + empty.toUpperCase(Locale.ROOT) + " *empty.jar\n" + sample + "  app-cli.jar\n";

        assertEquals(Map.of("empty.jar", empty, "app-cli.jar", sample), ChecksumManifest.parse(list));

        for (String bad : List.of("not-a-valid-sha256-line", "a".repeat(63) + "  short.jar", "a".repeat(64) + "  ../escape.jar")) {
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> ChecksumManifest.parse(bad), bad);
            assertTrue(refused.getMessage().contains("malformed line"), bad);
        }
    }

    // TODO-CASE Every line of the accepted set is read, with both line ends.
    @ParameterizedTest
    @ValueSource(strings = { "\n", "\r\n" })
    void acceptsTheValidLines(String lineEnd) {
        String entry = "a".repeat(64) + "  app-cli.jar" + lineEnd;

        assertEquals(Set.of("app-cli.jar", "other.jar", "starred.jar", "tabs.jar", ".con", "a..b", "console.jar", "com10.jar"),
                ChecksumManifest.parse(entry + String.join(lineEnd, VALID_LINES)).keySet());
    }

    // TODO-CASE Every line of the refused set, unsafe file names included, refuses the whole list.
    @ParameterizedTest
    @FieldSource("INVALID_LINES")
    void refusesTheInvalidLines(String line) {
        String list = "a".repeat(64) + "  app-cli.jar\n" + line + "\n";

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> ChecksumManifest.parse(list));
        assertTrue(refused.getMessage().contains("in SHA256SUMS manifest"), refused.getMessage());
    }

    // TODO-CASE A character that only some readers take for the end of a line ends none, so a comment that holds one is refused and no entry hides in it.
    @ParameterizedTest
    @ValueSource(strings = { "\r", "\u000B", "\f", "\u0085", "\u2028", "\u2029" })
    void anotherEndOfLineIsNone(String notALineEnd) {
        String list = "# comment" + notALineEnd + "a".repeat(64) + "  app-cli.jar\n";

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> ChecksumManifest.parse(list));
        assertTrue(refused.getMessage().contains("malformed line"), refused.getMessage());
    }

    // TODO-CASE A list that names one file twice, in another case or with another digest too, is refused.
    @ParameterizedTest
    @ValueSource(strings = { "app-cli.jar", "*app-cli.jar", "App-CLI.jar" })
    void refusesDuplicateEntries(String again) {
        for (String digest : List.of("a".repeat(64), "b".repeat(64))) {
            String list = "a".repeat(64) + "  app-cli.jar\n" + digest + "  " + again + "\n";

            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> ChecksumManifest.parse(list));
            assertTrue(refused.getMessage().startsWith("duplicate entry in SHA256SUMS manifest: "), refused.getMessage());
        }
    }

    // TODO-CASE A digest matches in any case of the expected one, and a mismatch is told apart from a missing or malformed expected digest.
    @Test
    void tellsAMismatchFromAMalformedDigest() {
        String actual = "ab".repeat(32);

        assertDoesNotThrow(() -> ChecksumManifest.verifyDigest("app-cli.jar", actual, actual.toUpperCase(Locale.ROOT)));
        for (String malformed : Arrays.asList(null, "deadbeef", "0".repeat(63) + "g")) {
            IOException refused = assertThrows(IOException.class, () -> ChecksumManifest.verifyDigest("app-cli.jar", actual, malformed));
            assertEquals(IOException.class, refused.getClass());
            assertTrue(refused.getMessage().contains("missing or malformed"), refused.getMessage());
        }
        IOException other = assertThrows(IOException.class, () -> ChecksumManifest.verifyDigest("app-cli.jar", actual, "0".repeat(64)));
        assertInstanceOf(ChecksumMismatchException.class, other);
        assertEquals("SHA-256 checksum mismatch for app-cli.jar", other.getMessage());
    }
}
