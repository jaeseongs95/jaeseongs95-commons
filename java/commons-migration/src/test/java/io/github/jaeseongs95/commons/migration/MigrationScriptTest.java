// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Digests;

@VeridgerKind("MIG")
class MigrationScriptTest {
    private static final String SQL = "CREATE TABLE demo (\n    id BIGINT NOT NULL\n);\n";

    @TempDir
    Path root;

    private void write(String file, String text) throws IOException {
        Path path = root.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    @FunctionalInterface
    private interface OnTheClasspath<T> {
        T call();
    }

    /** The folder of the test is on the classpath during the call, as a jar with these scripts would be. */
    private <T> T withRoot(OnTheClasspath<T> call) throws IOException {
        Thread thread = Thread.currentThread();
        ClassLoader before = thread.getContextClassLoader();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {root.toUri().toURL()}, before)) {
            thread.setContextClassLoader(loader);
            return call.call();
        } finally {
            thread.setContextClassLoader(before);
        }
    }

    private static List<MigrationScript> load(String folder) {
        return MigrationScript.load(new PathMatchingResourcePatternResolver(), folder);
    }

    /**
     * The digest a script is recorded with is the one of its text. A jar built from a checkout that wrote CRLF line ends therefore records what a jar built from an LF
     * checkout records, and a database migrated by the one is not found changed by the other.
     */
    @Test
    void aScriptWrittenWithCrLfHasTheDigestOfTheSameScriptWithLf() throws IOException {
        write("db/lf/V1__demo.sql", SQL);
        write("db/crlf/V1__demo.sql", SQL.replace("\n", "\r\n"));
        assertEquals(Digests.sha256Hex(SQL), withRoot(() -> load("db/lf")).getFirst().digest(), "an LF script keeps the digest it always had");
        assertEquals(Digests.sha256Hex(SQL), withRoot(() -> load("db/crlf")).getFirst().digest());
    }

    /** The order is the one of the numbers, not of the names (10 comes after 2); the folders inside the folder are read, and share the numbering. */
    @Test
    void theScriptsOfALocationAreLoadedInTheOrderOfTheirNumbers() throws IOException {
        write("db/order/V10__last.sql", SQL);
        write("db/order/V2__second.sql", SQL);
        write("db/order/V1__first.sql", SQL);
        write("db/order/modules/V3__inside.sql", SQL);
        write("db/order/modules/identity/V4__deeper.sql", SQL);
        assertEquals(List.of("V1__first.sql", "V2__second.sql", "V3__inside.sql", "V4__deeper.sql", "V10__last.sql"),
                withRoot(() -> load("db/order")).stream().map(MigrationScript::file).toList());
        assertEquals(10, withRoot(() -> MigrationScript.latestVersion(new PathMatchingResourcePatternResolver(), "classpath:db/order/")));
    }

    // TODO-CASE two scripts of one number in different folders are refused
    @Test
    void oneNumberInTwoFoldersIsRefused() throws IOException {
        write("db/split/V1__first.sql", SQL);
        write("db/split/modules/V1__second.sql", SQL);
        MigrationException refused = assertThrows(MigrationException.class, () -> withRoot(() -> load("db/split")));
        assertEquals(MigrationCode.DUPLICATE_VERSION, refused.code());
        assertEquals(1, refused.version().orElseThrow());
    }

    // TODO-CASE a file with no script name in a folder inside the location is refused by its name
    @Test
    void aFileWithoutAScriptNameInAFolderInsideIsRefused() throws IOException {
        write("db/inner/V1__first.sql", SQL);
        write("db/inner/modules/notes.txt", SQL);
        MigrationException refused = assertThrows(MigrationException.class, () -> withRoot(() -> load("db/inner")));
        assertEquals(MigrationCode.FILE_NAME, refused.code());
        assertEquals("notes.txt", refused.file().orElseThrow());
    }

    // TODO-CASE a location without the slash at its end is the same folder and what stands beside it is not read
    @Test
    void aLocationWithoutTheSlashAtItsEndIsTheSameFolder() throws IOException {
        write("db/slash/V1__first.sql", SQL);
        write("db/slash.txt", "not a script");
        String slashed = root.resolve("db/slash").toUri().toString();
        assertTrue(slashed.endsWith("/"), slashed);
        List<MigrationScript> scripts = load(slashed.substring(0, slashed.length() - 1));
        assertEquals(load(slashed), scripts);
        assertEquals(1, scripts.size());
        assertEquals(List.of("V1__first.sql"), withRoot(() -> load("db/slash")).stream().map(MigrationScript::file).toList());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-MIG-0027")
    @ValueSource(strings = {"Vnext__draft.sql", "V0__zero.sql", "V01__zero_led.sql", "V9999999999999999999999999__huge.sql", "V2__Upper.sql", "V2_one_line.sql",
        "V2__second.sql.bak", "notes.txt", "NOTES",
        "v2__x.sql", "V2x.sql", "V2__x.txt", "V1000000000__x.sql"})
    void aFileThatIsNoScriptIsRefusedByItsName(String file) throws IOException {
        write("db/named/V1__first.sql", SQL);
        write("db/named/" + file, SQL);
        MigrationException refused = assertThrows(MigrationException.class, () -> withRoot(() -> load("db/named")));
        assertEquals(MigrationCode.FILE_NAME, refused.code());
        assertEquals(file, refused.file().orElseThrow());
        assertTrue(refused.getMessage().contains(file), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0028")
    void aFolderWithoutAScriptIsAFailure() throws IOException {
        Files.createDirectories(root.resolve("db/empty"));
        for (String folder : List.of("db/empty", "db/absent")) {
            assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> withRoot(() -> load(folder))).code());
        }
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0029")
    void anEntryThatIsNoFileIsPassedOver() throws IOException {
        write("db/entries/V1__first.sql", "SELECT 1;\r\nSELECT 2;\r\n");
        write("db/entries/V2__empty.sql", "");
        write("db/entries/README", "");
        List<MigrationScript> scripts = withRoot(() -> load(root.resolve("db/entries").toUri().toString()));
        assertEquals(List.of("V1__first.sql", "V2__empty.sql"), scripts.stream().map(MigrationScript::file).toList());
        assertEquals("SELECT 1;\nSELECT 2;\n", scripts.getFirst().sql());
    }

    @Test
    void twoScriptsWithOneNumberAreRefused() throws IOException {
        write("db/twice/V1__first.sql", SQL);
        write("db/twice/V1__second.sql", SQL);
        MigrationException refused = assertThrows(MigrationException.class, () -> withRoot(() -> load("db/twice")));
        assertEquals(MigrationCode.DUPLICATE_VERSION, refused.code());
        assertEquals(1, refused.version().orElseThrow());
    }

    /** A script that is treated in a special way is known by the very file it is, not by one that looks like it: the name with its case, and the folder. */
    @Test
    void aScriptIsKnownByItsExactFileAndFolder() throws IOException {
        write("db/one/V1__demo.sql", SQL);
        write("db/other/V1__demo.sql", SQL);
        MigrationScript script = withRoot(() -> load("db/one")).getFirst();
        assertTrue(script.hasFileName("V1__demo.sql"));
        assertFalse(script.hasFileName("v1__demo.sql"));
        assertTrue(withRoot(() -> script.loadedFrom("db/one/V1__demo.sql")));
        assertFalse(withRoot(() -> script.loadedFrom("db/other/V1__demo.sql")));
    }

    /** A script may hold what a log must not. */
    @Test
    void theTextOfAScriptIsNotInItsDescription() {
        String text = new MigrationScript(7, "V7__example.sql", "SELECT 'private';".getBytes(StandardCharsets.UTF_8), "digest", "").toString();
        assertFalse(text.contains("private"), text);
        assertTrue(text.contains("V7__example.sql"), text);
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    void validatesRecordInvariantsAndDefensivelyCopiesBytes() {
        byte[] raw = "SELECT 1;".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> new MigrationScript(0, "V0__zero.sql", raw, "d", "s"));
        assertThrows(IllegalArgumentException.class, () -> new MigrationScript(-1, "V1__neg.sql", raw, "d", "s"));
        assertThrows(NullPointerException.class, () -> new MigrationScript(1, nullValue(), raw, "d", "s"));
        assertThrows(NullPointerException.class, () -> new MigrationScript(1, "V1__a.sql", nullValue(), "d", "s"));
        assertThrows(NullPointerException.class, () -> new MigrationScript(1, "V1__a.sql", raw, nullValue(), "s"));
        assertThrows(NullPointerException.class, () -> new MigrationScript(1, "V1__a.sql", raw, "d", nullValue()));

        byte[] input = "SELECT 1;".getBytes(StandardCharsets.UTF_8);
        MigrationScript script = new MigrationScript(1, "V1__a.sql", input, "d", "s");
        input[0] = 'X';
        assertEquals("SELECT 1;", new String(script.bytes(), StandardCharsets.UTF_8));
        byte[] exposed = script.bytes();
        exposed[0] = 'Y';
        assertEquals("SELECT 1;", new String(script.bytes(), StandardCharsets.UTF_8));
    }

    @Test
    void rejectsBlankOrWildcardLocationsAndInvalidVersionsWhenLoading() {
        MigrationScript script = new MigrationScript(1, "V1__a.sql", SQL.getBytes(StandardCharsets.UTF_8), "d", "s");
        for (String bad : List.of("", "   ", "db/*", "db/?", "db/{a,b}", "db/a}", "classpath*:", "classpath*:db/*")) {
            assertThrows(IllegalArgumentException.class, () -> load(bad));
            if (!bad.startsWith("classpath")) {
                assertThrows(IllegalArgumentException.class, () -> script.loadedFrom(bad));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> load(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> script.loadedFrom(nullValue()));
    }

    @Test
    void factoryOfComputesNormalizedDigestAndValidatesInputs() {
        MigrationScript lf = MigrationScript.of(3, "V3__sample.sql", SQL);
        MigrationScript crlf = MigrationScript.of(3, "V3__sample.sql", SQL.replace("\n", "\r\n"));
        assertEquals(3, lf.version());
        assertEquals("V3__sample.sql", lf.file());
        assertEquals("", lf.source());
        assertEquals(Digests.sha256Hex(SQL), lf.digest());
        assertEquals(lf.digest(), crlf.digest());
        assertThrows(IllegalArgumentException.class, () -> MigrationScript.of(0, "V0__bad.sql", SQL));
        assertThrows(IllegalArgumentException.class, () -> MigrationScript.of(1, "   ", SQL));
        assertThrows(NullPointerException.class, () -> MigrationScript.of(1, nullValue(), SQL));
        assertThrows(NullPointerException.class, () -> MigrationScript.of(1, "V1__bad.sql", nullValue()));
    }
}
