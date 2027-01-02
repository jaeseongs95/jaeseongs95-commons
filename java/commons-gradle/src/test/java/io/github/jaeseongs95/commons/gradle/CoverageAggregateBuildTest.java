// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The report of all modules ({@link CoverageAggregatePlugin}) in a real build: a root project, the modules {@code a} and {@code b} with coverage, and {@code tools}, a Java project that
 * offers none. Which run a method was called in says which execution data files the report read.
 */
@VeridgerKind("INT")
class CoverageAggregateBuildTest {
    @TempDir
    Path project;

    private GradleFixture build;

    @BeforeEach
    void writeTheBuild() throws IOException {
        build = new GradleFixture(project);
        build.write("settings.gradle.kts", """
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "aggregate-fixture"
                include("a", "b", "tools")
                """);
        build.write("gradle.properties", "group=example\ncommons.java.lombok=false\n");
        build.write("build.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.coverage-aggregate")
                }
                coverageAggregate {
                    executionData.from(layout.buildDirectory.asFileTree.matching { include("jacoco-ci/**/*.exec") })
                }
                """);
        build.write("tools/build.gradle.kts", "plugins { java }\n");
        for (String module : new String[] {"a", "b"}) {
            build.write(module + "/build.gradle.kts", """
                    plugins {
                        java
                        id("io.github.jaeseongs95.commons.java-conventions")
                    }
                    """);
        }
        build.write("a/src/main/java/Answer.java", """
                public final class Answer {
                    public static int first() {
                        return 1;
                    }

                    public static int second() {
                        return 2;
                    }
                }
                """);
        build.write("b/src/main/java/Other.java", """
                public final class Other {
                    public static int third() {
                        return 3;
                    }
                }
                """);
        test("b", "Other.third()");
    }

    private void test(String module, String call) throws IOException {
        build.write(module + "/src/test/java/CallTest.java", """
                import org.junit.jupiter.api.Test;

                class CallTest {
                    @Test
                    void calls() {
                        CALL;
                    }
                }
                """.replace("CALL", call));
    }

    /** Moves the execution data of the last test run of {@code a} to another place of the build. */
    private void keepAs(String path) throws IOException {
        Path target = build.resolve(path);
        Files.createDirectories(target.getParent());
        Files.move(build.resolve("a/build/jacoco/test.exec"), target);
    }

    private String report() throws IOException {
        return Files.readString(build.resolve("build/reports/jacoco/jacocoAggregateReport/jacocoAggregateReport.xml"));
    }

    private static boolean covered(String report, String method) {
        Matcher element = Pattern.compile("<method name=\"" + method + "\".*?</method>").matcher(report);
        assertTrue(element.find(), method + " is not in the report: " + report);
        return element.group().contains("<counter type=\"METHOD\" missed=\"0\" covered=\"1\"/>");
    }

    // TODO-CASE the report of all modules adds up the execution data that the runs of two systems left, in the folders a pipeline brought them to
    @Test
    void theDataOfBothSystemsAddsUp() throws IOException {
        test("a", "Answer.first()");
        build.succeeds(":a:test", "-Pcommons.coverage=true");
        keepAs("build/jacoco-ci/windows/a/build/jacoco/test.exec");
        test("a", "Answer.second()");
        build.succeeds(":a:test", "-Pcommons.coverage=true");
        keepAs("build/jacoco-ci/ubuntu/a/build/jacoco/test.exec");

        // No test runs here: what the report holds is what the two folders hold.
        build.succeeds(":jacocoAggregateReport");

        String report = report();
        assertTrue(covered(report, "first"), "the data of the Windows run is missing: " + report);
        assertTrue(covered(report, "second"), "the data of the Ubuntu run is missing: " + report);
    }

    // TODO-CASE the report of all modules measures the tests it is run with, reads every module and every execution data file beside a suite's own
    @Test
    void everyModuleAndEveryFileBesideASuitesOwnIsRead() throws IOException {
        test("a", "Answer.first()");
        build.succeeds(":a:test", "-Pcommons.coverage=true");
        keepAs("a/build/jacoco/databaseTest-other.exec");
        test("a", "Answer.second()");

        build.succeeds(":a:test", ":b:test", ":jacocoAggregateReport");

        String report = report();
        assertTrue(covered(report, "first"), report);
        assertTrue(covered(report, "second"), report);
        assertTrue(covered(report, "third"), report);
    }

    // TODO-CASE an excluded module is not in the report of all modules, and a choice that leaves no module is refused by the names of its properties
    @Test
    void theModulesAreChosenAndNoneIsRefused() throws IOException {
        test("a", "Answer.first()");

        build.succeeds(":a:test", ":b:test", ":jacocoAggregateReport", "-Pcommons.coverage.excludedModules=:b");

        String report = report();
        assertTrue(report.contains("<class name=\"Answer\""), report);
        assertFalse(report.contains("<class name=\"Other\""), report);
        String refused = build.fails("help", "-Pcommons.coverage.modules=").getOutput();
        assertTrue(refused.contains("commons.coverage.modules"), refused);
    }

    // TODO-CASE a module with coverage still publishes its java component, without the folders it offers to the reports of the build
    @Test
    void aModuleWithCoverageIsPublishedWithoutItsFolders() throws IOException {
        build.write("gradle.properties", "group=example\nversion=1.0\ncommons.java.lombok=false\n");
        build.write("b/build.gradle.kts", """
                plugins {
                    `java-library`
                    `maven-publish`
                    id("io.github.jaeseongs95.commons.coverage")
                }
                publishing {
                    publications {
                        create<MavenPublication>("maven") { from(components["java"]) }
                    }
                    repositories {
                        maven { url = uri(layout.buildDirectory.dir("repository")) }
                    }
                }
                """);
        Files.delete(build.resolve("b/src/test/java/CallTest.java"));

        build.succeeds(":b:publishAllPublicationsToMavenRepository");

        String metadata = Files.readString(build.resolve("b/build/repository/example/b/1.0/b-1.0.module"));
        assertFalse(metadata.contains("commons-main"), metadata);
    }
}
