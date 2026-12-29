// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/**
 * the check that build-logic is analyzed and measured. Each failing case removes one thing from a good input, so a check that ignored that part would turn the case green.
 *
 * <pre>
 * Case                                        Input                                                        Expected
 * good configuration and report               every entry and sourcefile present                           no problem
 * build-logic main not in sonar.sources       sources without the main folder                              a line per main file
 * build-logic test not in sonar.tests         tests without the test folder                                a line per test file
 * report not in xmlReportPaths                the list names another file                                  one line
 * a property is missing / blank               no key / blank value                                         a line naming the key
 * an entry names the folder above             the parent of the main folder                                no problem (it holds the files)
 * report lacks one main source                XML without the sourcefile of one file                       a line naming that file
 * report lacks a package of sources           XML without the package                                      a line per file of it
 * report is missing                           no file                                                      one line
 * report is not XML                           plain text                                                   one line
 * </pre>
 *
 * <p>Every report of these cases has the DOCTYPE JaCoCo writes, which names a {@code report.dtd} that is not there: one that is read is read without it.
 */
@VeridgerKind("UNIT")
class BuildLogicCoverageCheckTest {
    private static final String PACKAGE = "io/github/example/build";

    @TempDir
    Path root;

    private Path main;
    private Path test;
    private Path report;

    @BeforeEach
    void layout() throws IOException {
        main = root.resolve("build-logic/src/main/java");
        test = root.resolve("build-logic/src/test/java");
        report = root.resolve("build/reports/jacoco/buildLogic/buildLogic.xml");
        write(main.resolve(PACKAGE + "/A.java"));
        write(main.resolve(PACKAGE + "/B.java"));
        write(main.resolve("io/github/example/other/C.java"));
        write(test.resolve(PACKAGE + "/ATest.java"));
        write(test.resolve(PACKAGE + "/BTest.java"));
        writeReport(List.of(PACKAGE + "/A.java", PACKAGE + "/B.java", "io/github/example/other/C.java"));
    }

    private Map<String, String> good() {
        return Map.of(
                BuildLogicCoverageCheck.SOURCES, root.resolve("build.gradle.kts") + "," + root.resolve(".github") + "," + main,
                BuildLogicCoverageCheck.TESTS, test.toString(),
                BuildLogicCoverageCheck.XML_REPORT_PATHS, report.toString());
    }

    private List<String> sonar(Map<String, String> properties) {
        return BuildLogicCoverageCheck.sonarProblems(properties, main, test, report);
    }

    private static Map<String, String> with(Map<String, String> properties, String key, String value) {
        Map<String, String> changed = new HashMap<>(properties);
        changed.put(key, value);
        return changed;
    }

    @Test
    void aGoodConfigurationAndReportHaveNoProblem() {
        assertEquals(List.of(), sonar(good()));
        assertEquals(List.of(), BuildLogicCoverageCheck.reportProblems(report, main));
    }

    @Test
    void aMainSourceOutsideSonarSourcesIsReportedPerFile() {
        List<String> problems = sonar(with(good(), BuildLogicCoverageCheck.SOURCES, root.resolve("build.gradle.kts").toString()));
        assertEquals(3, problems.size(), problems.toString());
        assertTrue(problems.stream().allMatch(line -> line.startsWith("sonar.sources does not name ")), problems.toString());
        assertTrue(problems.stream().anyMatch(line -> line.contains("A.java")), problems.toString());
    }

    @Test
    void aTestSourceOutsideSonarTestsIsReportedPerFile() {
        List<String> problems = sonar(with(good(), BuildLogicCoverageCheck.TESTS, root.resolve("other/src/test/java").toString()));
        assertEquals(2, problems.size(), problems.toString());
        assertTrue(problems.stream().allMatch(line -> line.startsWith("sonar.tests does not name ")), problems.toString());
    }

    @Test
    void aReportOutsideTheXmlReportPathsIsReported() {
        List<String> problems = sonar(with(good(), BuildLogicCoverageCheck.XML_REPORT_PATHS, root.resolve("build/reports/jacoco/other.xml").toString()));
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.getFirst().startsWith("sonar.coverage.jacoco.xmlReportPaths does not name "), problems.toString());
    }

    @Test
    void theReportAmongOtherEntriesIsFound() {
        String list = root.resolve("a.xml") + "," + report + "," + root.resolve("b.xml");
        assertEquals(List.of(), sonar(with(good(), BuildLogicCoverageCheck.XML_REPORT_PATHS, list)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sonar.sources", "sonar.tests", "sonar.coverage.jacoco.xmlReportPaths"})
    void aMissingOrBlankPropertyIsNamed(String key) {
        Map<String, String> without = new HashMap<>(good());
        without.remove(key);
        for (Map<String, String> properties : List.of(without, with(good(), key, "  "))) {
            assertTrue(sonar(properties).stream().anyMatch(line -> line.startsWith(key + " is not set")), properties.toString());
        }
    }

    @Test
    void anEntryThatHoldsTheFilesIsEnough() {
        assertEquals(List.of(), sonar(with(good(), BuildLogicCoverageCheck.SOURCES, root.resolve("build-logic/src").toString())));
    }

    @Test
    void anEntryWhoseNameOnlyBeginsLikeTheFolderDoesNotHoldItsFiles() {
        assertEquals(3, sonar(with(good(), BuildLogicCoverageCheck.SOURCES, root.resolve("build-logic/src/main/jav").toString())).size());
    }

    @Test
    void aReportWithoutOneMainSourceNamesIt() throws IOException {
        writeReport(List.of(PACKAGE + "/A.java", "io/github/example/other/C.java"));
        List<String> problems = BuildLogicCoverageCheck.reportProblems(report, main);
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.getFirst().contains("has no sourcefile " + PACKAGE + "/B.java"), problems.toString());
    }

    @Test
    void aReportWithoutAPackageNamesEveryFileOfIt() throws IOException {
        writeReport(List.of("io/github/example/other/C.java"));
        assertEquals(2, BuildLogicCoverageCheck.reportProblems(report, main).size());
    }

    @Test
    void aSourceFileOfAnotherPackageWithTheSameNameDoesNotCount() throws IOException {
        writeReport(List.of(PACKAGE + "/A.java", "elsewhere/B.java", "io/github/example/other/C.java"));
        List<String> problems = BuildLogicCoverageCheck.reportProblems(report, main);
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.getFirst().contains(PACKAGE + "/B.java"), problems.toString());
    }

    @Test
    void aMissingReportIsOneProblemWithTheWayToProduceIt() throws IOException {
        Files.delete(report);
        List<String> problems = BuildLogicCoverageCheck.reportProblems(report, main);
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().contains("does not exist: run jacocoBuildLogicReport"), problems.toString());
    }

    @Test
    void aReportThatIsNotXmlIsOneProblem() throws IOException {
        Files.writeString(report, "not xml", StandardCharsets.UTF_8);
        List<String> problems = BuildLogicCoverageCheck.reportProblems(report, main);
        assertEquals(1, problems.size());
        assertTrue(problems.getFirst().contains("cannot be read as XML"), problems.toString());
    }

    /** The patterns as Sonar reads them, relative to the project's folder: {@code **} is any folders, {@code *} and {@code ?} stay within one name. A {@code **} that no slash
     * follows goes on through every folder, and a folder that ends with a slash names no file. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            build-logic/**                                     | A.java B.java C.java
            **                                                 | A.java B.java C.java
            **/build-logic/**                                  | A.java B.java C.java
            /build-logic/**                                    | A.java B.java C.java
            file:build-logic\\src\\main\\**                    | A.java B.java C.java
            product-app/**, **/B.java                          | B.java
            build-logic/src/main/java/io/github/example/*/A.java | A.java
            build-logic/src/main/java/io/github/example/build/?.java | A.java B.java
            **.java                                            | A.java B.java C.java
            build-logic/src/main/                              | ''
            product-app/**, build-logic2/**, *.java, build-logic/src/test/** | ''
            """)
    void anExclusionIsReportedForEachMainSourceItMatches(String stated, String excluded) {
        for (String key : List.of(BuildLogicCoverageCheck.EXCLUSIONS, BuildLogicCoverageCheck.GLOBAL_EXCLUSIONS)) {
            List<String> problems = sonar(with(good(), key, stated));
            assertTrue(problems.stream().allMatch(line -> line.startsWith(key + " excludes build-logic source ")), problems.toString());
            assertEquals(excluded, Stream.of("A.java", "B.java", "C.java").filter(name -> problems.stream().anyMatch(line -> line.contains(File.separator + name + " via")))
                    .collect(Collectors.joining(" ")), key + ": " + problems);
        }
    }

    @Test
    void sonarInclusionsMustRetainAllBuildLogicMainSources() {
        List<String> otherOnly = sonar(with(good(), BuildLogicCoverageCheck.INCLUSIONS, "product-app/**"));
        assertEquals(3, otherOnly.size(), otherOnly.toString());
        assertTrue(otherOnly.stream().allMatch(line -> line.startsWith("sonar.inclusions does not include build-logic source ")), otherOnly.toString());

        List<String> partial = sonar(with(good(), BuildLogicCoverageCheck.INCLUSIONS, "product-app/**, **/A.java"));
        assertEquals(2, partial.size(), partial.toString());
        assertTrue(partial.stream().noneMatch(line -> line.contains("A.java")), partial.toString());
        assertTrue(partial.stream().anyMatch(line -> line.contains("B.java")), partial.toString());
        assertTrue(partial.stream().anyMatch(line -> line.contains("C.java")), partial.toString());

        assertEquals(List.of(), sonar(with(good(), BuildLogicCoverageCheck.INCLUSIONS, "build-logic/**")));
        assertEquals(List.of(), sonar(with(good(), BuildLogicCoverageCheck.INCLUSIONS, "**.java")));
        assertEquals(3, sonar(with(good(), BuildLogicCoverageCheck.INCLUSIONS, "build-logic/")).size(), "a folder that ends with a slash includes no file");
        assertEquals(List.of(), sonar(with(good(), BuildLogicCoverageCheck.INCLUSIONS, " , ")));
    }

    @Test
    void sonarTestExclusionsAndInclusionsProtectBuildLogicTests() {
        List<String> excludedTests = sonar(with(good(), BuildLogicCoverageCheck.TEST_EXCLUSIONS, "build-logic/src/test/**"));
        assertEquals(2, excludedTests.size(), excludedTests.toString());
        assertTrue(excludedTests.stream().allMatch(line -> line.startsWith("sonar.test.exclusions excludes build-logic test ")), excludedTests.toString());

        List<String> globalExcludedTests = sonar(with(good(), BuildLogicCoverageCheck.GLOBAL_TEST_EXCLUSIONS, "**/*Test.java"));
        assertEquals(2, globalExcludedTests.size(), globalExcludedTests.toString());

        assertEquals(List.of(), sonar(with(good(), BuildLogicCoverageCheck.TEST_EXCLUSIONS, "build-logic/src/main/**, product-app/**")));

        List<String> partialTestInclusions = sonar(with(good(), BuildLogicCoverageCheck.TEST_INCLUSIONS, "**/ATest.java"));
        assertEquals(1, partialTestInclusions.size(), partialTestInclusions.toString());
        assertTrue(partialTestInclusions.getFirst().contains("BTest.java"), partialTestInclusions.toString());

        assertEquals(List.of(), sonar(with(good(), BuildLogicCoverageCheck.TEST_INCLUSIONS, "build-logic/src/test/**")));
    }

    @Test
    void sonarCoverageExclusionsMatchingBuildLogicAreReported() {
        List<String> excluded = sonar(with(good(), BuildLogicCoverageCheck.COVERAGE_EXCLUSIONS, "build-logic/**"));
        assertEquals(3, excluded.size(), excluded.toString());
        assertTrue(excluded.stream().allMatch(line -> line.startsWith("sonar.coverage.exclusions excludes build-logic source ")), excluded.toString());

        List<String> single = sonar(with(good(), BuildLogicCoverageCheck.COVERAGE_EXCLUSIONS, "**/C.java"));
        assertEquals(1, single.size(), single.toString());
        assertTrue(single.getFirst().contains("C.java"), single.toString());

        assertEquals(List.of(), sonar(with(good(), BuildLogicCoverageCheck.COVERAGE_EXCLUSIONS, "product-app/**")));
    }

    @Test
    void sonarSkipAndScannerSkipFlagsFailWhenTrue() {
        for (String skipKey : List.of(BuildLogicCoverageCheck.SKIP, BuildLogicCoverageCheck.SCANNER_SKIP)) {
            List<String> lower = sonar(with(good(), skipKey, "true"));
            assertEquals(1, lower.size(), lower.toString());
            assertTrue(lower.getFirst().startsWith(skipKey + " is true"), lower.toString());

            List<String> trimmedUpper = sonar(with(good(), skipKey, " TRUE "));
            assertEquals(1, trimmedUpper.size(), trimmedUpper.toString());

            assertEquals(List.of(), sonar(with(good(), skipKey, "false")));
            assertEquals(List.of(), sonar(with(good(), skipKey, "  ")));
        }
    }

    @Test
    void patternsAreReadFromTheProjectBaseDirThatIsSet() {
        Map<String, String> fromBuildLogic = with(good(), BuildLogicCoverageCheck.EXCLUSIONS, "src/main/**");
        assertEquals(List.of(), sonar(fromBuildLogic), "the project's folder has no src/main");
        assertEquals(3, sonar(with(fromBuildLogic, BuildLogicCoverageCheck.PROJECT_BASE_DIR, root.resolve("build-logic").toString())).size());
    }

    @Test
    void aProjectBaseDirThatDoesNotHoldBuildLogicIsReportedPerFile() {
        List<String> disjointBase = sonar(with(good(), BuildLogicCoverageCheck.PROJECT_BASE_DIR, root.resolve("other-module").toString()));
        assertEquals(5, disjointBase.size(), disjointBase.toString());
        assertTrue(disjointBase.stream().allMatch(line -> line.startsWith("sonar.projectBaseDir ")), disjointBase.toString());
    }

    /** Where the project's folder is not known, no source can be shown to be among those included. */
    @Test
    void inclusionsWithNoKnownProjectFolderIncludeNothing() {
        Map<String, String> properties = with(good(), BuildLogicCoverageCheck.INCLUSIONS, "build-logic/**");
        assertEquals(3, BuildLogicCoverageCheck.sonarProblems(properties, null, main, test, report).size());
    }

    // a key of one module, <module>.<key>

    /** {@code :build-logic} names the module's folder, {@code :} and the project's own key name the root project. */
    @ParameterizedTest
    @CsvSource(textBlock = """
            build-logic.sonar.exclusions, src/main/**, 3
            :build-logic.sonar.coverage.exclusions, build-logic/**, 3
            :build-logic.sonar.test.inclusions, src/test/java/other/**, 2
            :build-logic.sonar.skip, true, 1
            :.sonar.skip, true, 1
            example-project.sonar.exclusions, build-logic/**, 3
            :product-app.sonar.exclusions, **, 0
            :product-app.sonar.skip, true, 0
            """)
    void aKeyOfAModuleIsCheckedWhereTheModuleHoldsBuildLogic(String key, String value, int problems) {
        List<String> found = sonar(with(with(good(), "sonar.projectKey", "example-project"), key, value));

        assertEquals(problems, found.size(), found.toString());
        assertTrue(found.stream().allMatch(line -> line.startsWith(key + " ")), found.toString());
    }

    @Test
    void aModuleElsewhereThatListsBuildLogicFilesIsCheckedForThose() {
        Map<String, String> module = new HashMap<>(good());
        module.put(":custom.sonar.projectBaseDir", root.resolve("custom").toString());
        module.put(":custom.sonar.sources", main.toString());
        assertEquals(List.of("A.java"), excludedNames(with(module, ":custom.sonar.exclusions", "**/A.java"), ":custom.sonar.exclusions excludes "));
        assertEquals(List.of(), sonar(with(module, ":custom.sonar.inclusions", "build-logic/**")), "a file outside the module's folder is named from the project's");

        Map<String, String> tests = new HashMap<>(good());
        tests.put(":custom.sonar.projectBaseDir", root.resolve("custom").toString());
        tests.put(":custom.sonar.tests", test.toString());
        assertEquals(List.of("ATest.java"), excludedNames(with(tests, ":custom.sonar.test.exclusions", "**/ATest.java"), ":custom.sonar.test.exclusions excludes "));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0012")
    void anInclusionOfAModuleMayBeRelativeToTheModuleOrToTheProject() {
        String key = ":build-logic.sonar.inclusions";
        assertEquals(List.of(), sonar(with(good(), key, "build-logic/src/main/java/**/*.java")), "relative to the project's folder");
        assertEquals(List.of(), sonar(with(good(), key, "src/main/java/**/*.java")), "relative to the module's folder");

        List<String> problems = sonar(with(good(), key, "product-app/src/main/java/**/*.java"));
        assertEquals(3, problems.size(), problems.toString());
        assertTrue(problems.stream().allMatch(line -> line.startsWith(key + " does not include build-logic source ")), problems.toString());
    }

    /** The file names of the problems, each of which begins with {@code start}. */
    private List<String> excludedNames(Map<String, String> properties, String start) {
        List<String> problems = sonar(properties);
        assertTrue(problems.stream().allMatch(line -> line.startsWith(start)), problems.toString());
        // The pattern after " via" may hold the separator too (on a system whose separator is /), so the name is cut from the path before it.
        return problems.stream().map(line -> line.substring(0, line.indexOf(" via"))).map(path -> path.substring(path.lastIndexOf(File.separatorChar) + 1)).toList();
    }

    /** JaCoCo writes the counters of a package beside its sources, and names the default package with an empty text. */
    @Test
    void aSourceOfTheDefaultPackageIsFoundBesideThePackagesCounters() throws IOException {
        Path sources = root.resolve("default/src");
        write(sources.resolve("DefaultPackage.java"));
        Files.writeString(report, "<report name=\"x\">\n<package name=\"\">\n<counter type=\"LINE\" missed=\"0\" covered=\"1\"/>\n<sourcefile name=\"DefaultPackage.java\"/>\n</package>\n</report>",
                StandardCharsets.UTF_8);

        assertEquals(List.of(), BuildLogicCoverageCheck.reportProblems(report, sources));
    }

    private void writeReport(List<String> sourceFiles) throws IOException {
        StringBuilder xml = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
                <report name="build-logic">
                """);
        String open = null;
        for (String file : sourceFiles.stream().sorted().toList()) {
            String folder = file.substring(0, file.lastIndexOf('/'));
            if (!folder.equals(open)) {
                if (open != null) {
                    xml.append("</package>\n");
                }
                xml.append("<package name=\"").append(folder).append("\">\n");
                open = folder;
            }
            xml.append("<sourcefile name=\"").append(file.substring(file.lastIndexOf('/') + 1)).append("\"><counter type=\"LINE\" missed=\"1\" covered=\"1\"/></sourcefile>\n");
        }
        if (open != null) {
            xml.append("</package>\n");
        }
        xml.append("</report>\n");
        Files.createDirectories(report.getParent());
        Files.writeString(report, xml, StandardCharsets.UTF_8);
    }

    private static void write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class X {}\n", StandardCharsets.UTF_8);
    }
}
