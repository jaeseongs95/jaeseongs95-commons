// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The source files of reports: one file has one name, however a report writes it. */
@VeridgerKind("UNIT")
class ReportSourcesTest {

    @TempDir
    Path work;

    // TODO-CASE A source file that reports name relative and absolute, with and without dot steps, has one name, found on this computer or not.
    @Test
    void aFileNamedInDifferentWaysIsOneFile() throws IOException {
        Path source = Files.createDirectory(work.resolve("src")).resolve("a.js");
        Files.writeString(source, "a();\n");
        Path report = work.resolve("coverage").resolve("lcov.info");
        // as a reader of lcov hands a name on: with "/"
        String root = work.toString().replace('\\', '/');

        for (String name : List.of("src/a.js", "./src/a.js", root + "/src/a.js", root + "/coverage/../src/./a.js")) {
            assertEquals(root + "/src/a.js", ReportSources.placed(report, name), name);
        }
        assertEquals("gone/b.js", ReportSources.placed(report, "gone/b.js"));
        assertEquals("gone/b.js", ReportSources.placed(report, "gone/./b.js"));
    }

    // TODO-CASE A relative name is the file of the nearest folder above the report, and a name that is no path of the file system comes back as it is.
    @Test
    void theNearestFolderAboveTheReportHasTheFile() throws IOException {
        Path outer = Files.createDirectory(work.resolve("src")).resolve("a.js");
        Path inner = Files.createDirectories(work.resolve("pack").resolve("src")).resolve("a.js");
        Files.writeString(outer, "outer");
        Files.writeString(inner, "inner");
        Path report = work.resolve("pack").resolve("coverage").resolve("lcov.info");

        assertEquals(inner.toString().replace('\\', '/'), ReportSources.placed(report, "src/a.js"));
        assertEquals("a\0b", ReportSources.placed(report, "a\0b"));
    }
}
