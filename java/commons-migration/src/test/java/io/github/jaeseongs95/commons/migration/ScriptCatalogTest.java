// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("MIG")
class ScriptCatalogTest {
    private static final int MAX = 64;

    /** A jar of entries given as name and content by turns. */
    private static ZipInputStream jar(String... entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int i = 0; i < entries.length; i += 2) {
                zip.putNextEntry(new ZipEntry(entries[i]));
                zip.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()));
    }

    private static List<MigrationScript> read(String... entries) throws IOException {
        return ScriptCatalog.read(jar(entries), "db", MAX);
    }

    // TODO-CASE the scripts of a folder of a jar and of its folders are read in number order and other entries are passed over
    @Test
    void theScriptsOfTheFolderAreReadInNumberOrder() throws IOException {
        List<MigrationScript> scripts = read("db/", "", "db/b/V2__b.sql", "two", "other/V9__x.sql", "no", "db/V1__a.sql", "one", "db-templates/grants.sql", "no");

        assertEquals(List.of("V1__a.sql", "V2__b.sql"), scripts.stream().map(MigrationScript::file).toList());
        assertEquals(MigrationScript.of(1, "V1__a.sql", "one").digest(), scripts.getFirst().digest());
    }

    // TODO-CASE line ends CRLF and LF give the same digest
    @Test
    void aScriptThatDiffersInItsLineEndsIsTheSame() throws IOException {
        assertFalse(ScriptCatalog.extendsBy(read("db/V1__a.sql", "a\nb\n"), read("db/V1__a.sql", "a\r\nb\r\n")));
    }

    // TODO-CASE a file without a script name, a number used twice or left out, a script over the limit and an empty folder are refused
    @ParameterizedTest
    @CsvSource({
        "db/README.md, db/V1__a.sql, FILE_NAME",
        "db/V10000000000__a.sql, db/V1__a.sql, FILE_NAME",
        "db/V1__a.sql, db/V1__b.sql, DUPLICATE_VERSION",
        "db/V1__a.sql, db/V3__b.sql, GAP",
        "other/V1__a.sql, other/V2__b.sql, FAILED"
    })
    void aCatalogThatIsNotWholeIsRefused(String first, String second, MigrationCode code) {
        assertEquals(code, assertThrows(MigrationException.class, () -> read(first, "x", second, "y")).code());
    }

    // TODO-CASE a script of the largest size is read and one byte more is refused
    @Test
    void aScriptOverTheLimitIsRefused() throws IOException {
        assertEquals(MAX, read("db/V1__a.sql", "a".repeat(MAX)).getFirst().bytes().length);

        MigrationException refused = assertThrows(MigrationException.class, () -> read("db/V1__a.sql", "a".repeat(MAX + 1)));
        assertEquals(MigrationCode.FAILED, refused.code());
        assertEquals("V1__a.sql", refused.file().orElseThrow());
    }

    // TODO-CASE appended scripts extend the shipped ones, the same scripts do not, and a removed or rewritten one is refused
    @Test
    void onlyAppendedScriptsExtendTheShippedOnes() throws IOException {
        List<MigrationScript> shipped = read("db/V1__a.sql", "one", "db/V2__b.sql", "two");
        List<MigrationScript> longer = new ArrayList<>(shipped);
        longer.add(MigrationScript.of(3, "V3__c.sql", "three"));

        assertTrue(ScriptCatalog.extendsBy(shipped, longer));
        assertFalse(ScriptCatalog.extendsBy(shipped, shipped));
        assertEquals(MigrationCode.MISSING, assertThrows(MigrationException.class, () -> ScriptCatalog.extendsBy(longer, shipped)).code());
        assertEquals(MigrationCode.CHANGED, assertThrows(MigrationException.class,
                () -> ScriptCatalog.extendsBy(shipped, read("db/V1__a.sql", "one", "db/V2__b.sql", "other"))).code());
        assertEquals(MigrationCode.CHANGED, assertThrows(MigrationException.class,
                () -> ScriptCatalog.extendsBy(shipped, read("db/V1__a.sql", "one", "db/V2__renamed.sql", "two"))).code());
    }
}
