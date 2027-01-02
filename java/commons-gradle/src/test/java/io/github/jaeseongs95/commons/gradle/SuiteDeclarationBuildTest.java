// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The suites a module declares ({@link TestSuites#suite}, {@link TestSuites#split}) and what applies to them, each in a real build with the property prefix {@code product}.
 */
@VeridgerKind("INT")
class SuiteDeclarationBuildTest {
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
                rootProject.name = "suite-fixture"
                include("other")
                """);
        build.write("gradle.properties", """
                group=example
                commons.propertyPrefix=product
                product.java.lombok=false
                product.test.database.default.url=jdbc:postgresql://127.0.0.1:1/{account}
                product.test.database.default.user=first
                product.test.database.default.passwordFile=dev/test.pw
                """);
        build.write("other/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.test-conventions")
                }
                """);
    }

    private String line(String output, String start) {
        return output.lines().filter(text -> text.startsWith(start)).findFirst().orElseThrow(() -> new AssertionError(start + " is not shown: " + output));
    }

    // TODO-CASE a declared suite on the database is given the database and its stated forks, and a suite beside it gets neither the database nor those forks
    @Test
    void aSuiteOnTheDatabaseIsGivenItAndTheOthersAreNot() throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.database-tests")
                }
                testSuites {
                    suite("integrationTest") { forks.set(4) }
                    suite("processTest") { forks.set(2) }
                    suite("systemTest")
                }
                databaseTests {
                    maxParallelForks.set(3)
                    runsOnTheDatabase("integrationTest", "systemTest")
                }
                val shown = listOf("integrationTest", "processTest", "systemTest").map { tasks.named<Test>(it).get() }
                tasks.register("show") {
                    val lines = shown.map { "${it.name} forks=${it.maxParallelForks} database=${it.systemProperties["product.test.database.user"]};" }
                    doLast { lines.forEach(::println) }
                }
                """);

        String output = build.succeeds(":show").getOutput();
        assertEquals("integrationTest forks=4 database=first;", line(output, "integrationTest "));
        assertEquals("processTest forks=2 database=null;", line(output, "processTest "));
        assertEquals("systemTest forks=3 database=first;", line(output, "systemTest "));

        String stated = build.succeeds(":show", "-Pproduct.test.forks=5").getOutput();
        assertEquals("integrationTest forks=5 database=first;", line(stated, "integrationTest "));
        assertEquals("processTest forks=5 database=null;", line(stated, "processTest "));
        assertEquals("systemTest forks=5 database=first;", line(stated, "systemTest "));
    }

    // TODO-CASE the suites that fill the processors run a thread for each and share one limit of tasks at a time, and the other suites do not take part
    @Test
    void theSuitesThatFillTheProcessorsShareALimit() throws IOException {
        build.write("build.gradle.kts", """
                import org.gradle.api.internal.TaskInternal

                plugins {
                    java
                    id("io.github.jaeseongs95.commons.test-conventions")
                }
                testSuites {
                    suite("test") { fillsProcessors() }
                    suite("repositoryScanTest") { fillsProcessors() }
                    suite("processTest")
                }
                val shown = listOf("test", "repositoryScanTest", "processTest").map { tasks.named<Test>(it).get() }
                val processors = gradle.sharedServices.registrations.getByName("testProcessors")
                tasks.register("show") {
                    val lines = shown.map {
                        "${it.name} limited=${(it as TaskInternal).requiredServices.isServiceRequired(processors.service)} parallel=${it.systemProperties["junit.jupiter.execution.parallel.enabled"]};"
                    } + "limit ${processors.maxParallelUsages.get()}"
                    doLast { lines.forEach(::println) }
                }
                """);

        String output = build.succeeds(":show").getOutput();

        assertEquals("test limited=true parallel=true;", line(output, "test "));
        assertEquals("repositoryScanTest limited=true parallel=true;", line(output, "repositoryScanTest "));
        assertEquals("processTest limited=false parallel=null;", line(output, "processTest "));
        assertEquals("limit 1", line(output, "limit "));
    }

    // TODO-CASE a split that runs alone comes after every other test task of every module, and check runs it with the suite it is split off
    @Test
    void aSplitThatRunsAloneComesAfterTheTestsOfTheBuild() throws IOException {
        String script = """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.test-conventions")
                }
                testSuites {
                    suite("integrationTest")
                    suite("processTest")
                    split("processTest", "timedProcessTest", "timed") { alone() }
                }
                """;
        build.write("build.gradle.kts", script);
        build.write("other/build.gradle.kts", script);

        // With isolated projects: the split of a module below the root reads the paths of the other modules.
        String output = build.succeeds("check", "--dry-run", "-Dorg.gradle.isolated-projects=true").getOutput();

        List<String> tasks = output.lines().filter(text -> text.startsWith(":") && text.endsWith(" SKIPPED")).map(text -> text.substring(0, text.indexOf(' '))).toList();
        List<String> others = List.of(":test", ":integrationTest", ":processTest", ":other:test", ":other:integrationTest", ":other:processTest");
        Stream.of(":timedProcessTest", ":other:timedProcessTest").forEach(timed -> others.forEach(
                task -> assertTrue(tasks.indexOf(task) >= 0 && tasks.indexOf(task) < tasks.indexOf(timed), task + " before " + timed + ": " + output)));
    }

    // TODO-CASE a split runs the tests of its tag with the classes of its suite, and the suite runs the others
    @Test
    void aSplitRunsTheTestsOfItsTagAndItsSuiteTheOthers() throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.java-conventions")
                }
                testSuites {
                    suite("processTest")
                    split("processTest", "timedProcessTest", "timed") { alone() }
                }
                """);
        build.write("src/main/java/Answer.java", "public class Answer {\n    public static int get() {\n        return 42;\n    }\n}\n");
        build.write("src/processTest/java/PlainTest.java", suiteTest("PlainTest", ""));
        build.write("src/processTest/java/TimedTest.java", suiteTest("TimedTest", "@org.junit.jupiter.api.Tag(\"timed\")"));

        build.succeeds(":check");

        assertEquals(List.of("TEST-PlainTest.xml"), results("processTest"));
        assertEquals(List.of("TEST-TimedTest.xml"), results("timedProcessTest"));
    }

    // TODO-CASE a build whose database tests are suites of their own has no databaseTest task, and test leaves out no test by the database tag
    @Test
    void theTaggedSuiteCanBeLeftOut() throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.database-tests")
                }
                val excluded = (tasks.named<Test>("test").get().options as JUnitPlatformOptions).excludeTags
                tasks.register("show") {
                    val line = "databaseTest=${"databaseTest" in tasks.names} excluded=$excluded"
                    doLast { println(line) }
                }
                """);

        String with = line(build.succeeds(":show").getOutput(), "databaseTest=");
        assertTrue(with.startsWith("databaseTest=true "), with);
        assertEquals(Set.of("database", "dbms-migration"), Set.of(with.substring(with.indexOf('[') + 1, with.indexOf(']')).split(", ")));

        String without = line(build.succeeds(":show", "-Pproduct.test.database.taggedSuite=false").getOutput(), "databaseTest=");
        assertEquals("databaseTest=false excluded=[dbms-migration]", without);
    }

    // TODO-CASE a suite that is not declared is refused by its name where the database tests and the splits name it
    @Test
    void aSuiteThatIsNotDeclaredIsRefused() throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.database-tests")
                }
                if (providers.gradleProperty("split").isPresent) {
                    testSuites.split("integratonTest", "slowTest", "slow") { }
                } else {
                    databaseTests.runsOnTheDatabase("integratonTest")
                }
                """);

        BuildResult database = build.fails("help");
        BuildResult split = build.fails("help", "-Psplit=true");

        assertTrue(database.getOutput().contains("there is no suite integratonTest"), database.getOutput());
        assertTrue(split.getOutput().contains("testSuites.split: there is no suite integratonTest"), split.getOutput());
    }

    // TODO-CASE the test time summary comes after the tests of every suite of every module, with no coverage plugin in the build
    @Test
    void theSummaryComesAfterTheTestsOfModulesWithoutCoverage() throws IOException {
        build.write("build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.test-conventions")
                    id("io.github.jaeseongs95.commons.test-time-summary")
                }
                testSuites {
                    suite("processTest")
                }
                """);

        // Asked for first, so that only the order the plugin states puts it last.
        String output = build.succeeds("testTimeSummary", "check", "--dry-run").getOutput();

        List<String> tasks = output.lines().filter(text -> text.startsWith(":") && text.endsWith(" SKIPPED")).map(text -> text.substring(0, text.indexOf(' '))).toList();
        Stream.of(":test", ":processTest", ":other:test").forEach(
                task -> assertTrue(tasks.indexOf(task) >= 0 && tasks.indexOf(task) < tasks.indexOf(":testTimeSummary"), task + " before the summary: " + output));
    }

    private static String suiteTest(String name, String annotation) {
        return """
                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.Test;

                ANNOTATION
                class NAME {
                    @Test
                    void readsTheMainCode() {
                        assertEquals(42, Answer.get());
                    }
                }
                """.replace("ANNOTATION", annotation).replace("NAME", name);
    }

    /** The result files of a task, one for each test class that ran. */
    private List<String> results(String task) throws IOException {
        try (Stream<Path> files = Files.list(build.resolve("build/test-results/" + task))) {
            return files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".xml")).sorted().toList();
        }
    }
}
