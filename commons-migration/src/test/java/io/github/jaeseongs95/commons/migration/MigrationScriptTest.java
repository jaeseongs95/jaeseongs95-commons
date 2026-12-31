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

import io.github.jaeseongs95.commons.base.Digests;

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

    /**
     * The digest a script is recorded with is the one of its text. A jar built from a checkout that wrote CRLF line ends therefore records what a jar built from an LF
     * checkout records, and a database migrated by the one is not found changed by the other.
     */
    @Test
    void aScriptWrittenWithCrLfHasTheDigestOfTheSameScriptWithLf() throws IOException {
        write("db/lf/V1__demo.sql", SQL);
        write("db/crlf/V1__demo.sql", SQL.replace("\n", "\r\n"));
        assertEquals(Digests.sha256Hex(SQL), withRoot(() -> MigrationScript.load("db/lf")).getFirst().digest(), "an LF script keeps the digest it always had");
        assertEquals(Digests.sha256Hex(SQL), withRoot(() -> MigrationScript.load("db/crlf")).getFirst().digest());
    }

    /** The order is the one of the numbers, not of the names (10 comes after 2), over the folder and its subfolders; a file that has no number is no script. */
    @Test
    void theScriptsOfALocationAreLoadedInTheOrderOfTheirNumbers() throws IOException {
        write("db/order/V10__last.sql", SQL);
        write("db/order/modules/V2__second.sql", SQL);
        write("db/order/V1__first.sql", SQL);
        write("db/order/Vnext__draft.sql", SQL);
        assertEquals(List.of("V1__first.sql", "V2__second.sql", "V10__last.sql"), withRoot(() -> MigrationScript.load("db/order")).stream().map(MigrationScript::file).toList());
    }

    @Test
    void twoScriptsWithOneNumberAreRefused() throws IOException {
        write("db/twice/V1__first.sql", SQL);
        write("db/twice/modules/V1__second.sql", SQL);
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> withRoot(() -> MigrationScript.load("db/twice"))).code());
    }

    /** A script that is treated in a special way is known by the very file it is, not by one that looks like it: the name with its case, and the folder. */
    @Test
    void aScriptIsKnownByItsExactFileAndFolder() throws IOException {
        write("db/one/V1__demo.sql", SQL);
        write("db/other/V1__demo.sql", SQL);
        MigrationScript script = withRoot(() -> MigrationScript.load("db/one")).getFirst();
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
    void rejectsBlankOrWildcardLocationsAndInvalidVersionsWhenLoading() throws IOException {
        MigrationScript script = new MigrationScript(1, "V1__a.sql", SQL.getBytes(StandardCharsets.UTF_8), "d", "s");
        for (String bad : List.of("", "   ", "db/*", "db/?", "db/{a,b}", "db/a}")) {
            assertThrows(IllegalArgumentException.class, () -> MigrationScript.load(bad));
            assertThrows(IllegalArgumentException.class, () -> script.loadedFrom(bad));
        }
        assertThrows(IllegalArgumentException.class, () -> MigrationScript.load(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> script.loadedFrom(nullValue()));

        write("db/zero/V0__zero.sql", SQL);
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> withRoot(() -> MigrationScript.load("db/zero"))).code());

        write("db/overflow/V9999999999999999999999999__huge.sql", SQL);
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> withRoot(() -> MigrationScript.load("db/overflow"))).code());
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
