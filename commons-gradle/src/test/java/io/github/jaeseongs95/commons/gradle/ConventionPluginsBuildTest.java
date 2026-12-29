// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * What the convention plugins do to the tests of a module, in a real build of one module that applies {@code io.github.jaeseongs95.commons.database-tests}, with the property prefix
 * {@code product}. Its tests use no database: which of them a task runs, and with which JVM arguments, is what the results of the task say.
 *
 * <pre>
 * Case                       Input                                                    Expected
 * default tests              :database:test                                           the test without the tag ran and the tagged ones did not
 * database tests             :database:businessDbTest                                 the tagged test ran and the others did not
 * separate tag               :database:exampleTest                                    only the test of that tag ran
 * product variables          the isolation properties of the product                  the test JVM sees the folder of the task and the stated value
 * processors not stated      no product.test.cpus                                     the test JVM has no ActiveProcessorCount
 * processors stated          -Pproduct.test.cpus=2                                    the test JVM has ActiveProcessorCount=2
 * a part of the suite        -Pproduct.test.parts=true                                the part runs its classes and the suite's task runs none
 * connection not in full     the URL alone, for the suite and for a part of it        the task fails, names what is missing, and no test ran
 * </pre>
 */
class ConventionPluginsBuildTest {
    @TempDir
    static Path folder;

    private static GradleFixture build;

    @BeforeAll
    static void writeTheBuild() throws IOException {
        build = new GradleFixture(folder);
        build.write("settings.gradle.kts", """
                dependencyResolutionManagement {
                    repositories {
                        mavenCentral()
                    }
                }
                rootProject.name = "conventions-fixture"
                include("database")
                """);
        build.write("gradle.properties", """
                group=example
                commons.propertyPrefix=product
                product.test.businessDb.default.url=jdbc:postgresql://127.0.0.1:55434/{account}
                product.test.businessDb.default.user=product_test
                product.test.businessDb.default.passwordFile=dev/test.pw
                product.test.dbms.products=mariadb
                product.test.dbms.product.mariadb.driver=org.mariadb.jdbc:mariadb-java-client
                product.test.dbms.product.mariadb.url=jdbc:mariadb://127.0.0.1:55441/product
                product.test.dbms.product.mariadb.user=product_other
                product.test.dbms.product.mariadb.passwordFile=dev/other.pw
                product.test.isolation.folders=PRODUCT_STATE_DIR:state
                product.test.isolation.environment=PRODUCT_TRAY_ENABLED=false
                """);
        build.write("build.gradle.kts", "");
        build.write("database/build.gradle.kts", """
                plugins {
                    id("io.github.jaeseongs95.commons.database-tests")
                }
                businessDb {
                    separateTest("exampleTest", "example")
                }
                testSuites {
                    part("businessDbTestPart1") { }
                    part("testPart1") {
                        include.add("PlainTest")
                    }
                }
                """);
        build.write("database/src/test/java/PlainTest.java", test("PlainTest", ""));
        build.write("database/src/test/java/TaggedTest.java", test("TaggedTest", "@org.junit.jupiter.api.Tag(\"business-db\")"));
        build.write("database/src/test/java/ExampleTest.java",
                test("ExampleTest", "@org.junit.jupiter.api.Tag(\"business-db\")\n@org.junit.jupiter.api.Tag(\"example\")"));
    }

    private static String test(String name, String annotation) {
        return """
                import java.lang.management.ManagementFactory;
                import org.junit.jupiter.api.Test;

                ANNOTATION
                class NAME {
                    @Test
                    void runs() {
                        System.out.println("jvm arguments " + ManagementFactory.getRuntimeMXBean().getInputArguments());
                        System.out.println("environment " + System.getenv("PRODUCT_STATE_DIR") + " " + System.getenv("PRODUCT_TRAY_ENABLED"));
                    }
                }
                """.replace("ANNOTATION", annotation).replace("NAME", name);
    }

    /** The result files of a task, one for each test class that ran. */
    private static List<String> results(String task) throws IOException {
        Path results = build.resolve("database/build/test-results/" + task);
        if (!Files.isDirectory(results)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(results)) {
            return files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".xml")).sorted().toList();
        }
    }

    private static String jvmArguments() throws IOException {
        return Files.readString(build.resolve("database/build/test-results/test/TEST-PlainTest.xml")).lines().filter(line -> line.contains("jvm arguments")).findFirst().orElseThrow();
    }

    @Test
    void theTestsOfTheDatabaseAreATaskOfTheirOwnThatTheDefaultTestLeavesOut() throws IOException {
        build.succeeds(":database:test", ":database:businessDbTest");

        assertEquals(List.of("TEST-PlainTest.xml"), results("test"));
        assertEquals(List.of("TEST-TaggedTest.xml"), results("businessDbTest"));
    }

    @Test
    void aTestOfASeparateTagRunsInItsOwnTaskOnly() throws IOException {
        build.succeeds(":database:test", ":database:businessDbTest", ":database:exampleTest");

        assertEquals(List.of("TEST-PlainTest.xml"), results("test"));
        assertEquals(List.of("TEST-TaggedTest.xml"), results("businessDbTest"));
        assertEquals(List.of("TEST-ExampleTest.xml"), results("exampleTest"));
    }

    @Test
    void theVariablesOfTheProductNameFoldersAndValuesOfTheTask() throws IOException {
        build.succeeds(":database:test");

        String environment = Files.readString(build.resolve("database/build/test-results/test/TEST-PlainTest.xml")).lines().filter(line -> line.contains("environment ")).findFirst()
                .orElseThrow();
        assertTrue(environment.contains("isolated") && environment.endsWith("state false"), environment);
    }

    @Test
    void aTestJvmSeesTheProcessorsOfTheMachineUnlessTheirNumberIsStated() throws IOException {
        build.succeeds(":database:test");
        assertFalse(jvmArguments().contains("ActiveProcessorCount"), jvmArguments());

        build.succeeds(":database:test", "-Pproduct.test.cpus=2");
        assertTrue(jvmArguments().contains("-XX:ActiveProcessorCount=2"), jvmArguments());
    }

    @Test
    void aSuiteWithPartsRunsItsTestsInThemAndNotInItsOwnTask() throws IOException {
        BuildResult result = build.succeeds(":database:clean", ":database:test", "-Pproduct.test.parts=true");

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(result, ":database:testPart1"));
        assertEquals(TaskOutcome.SKIPPED, GradleFixture.outcome(result, ":database:test"));
        assertEquals(List.of("TEST-PlainTest.xml"), results("testPart1"));
        assertEquals(List.of(), results("test"));
    }

    /** A run that names another product gives the database tasks that product's test server, not PostgreSQL's. */
    @Test
    void theTestsOfTheDatabaseRunOnTheProductTheRunNames() throws IOException {
        build.succeeds(":database:clean", ":database:businessDbTest", "-Pproduct.test.dbms=mariadb");

        String run = Files.readString(build.resolve("database/build/test-results/businessDbTest/TEST-TaggedTest.xml"));
        assertTrue(run.contains("-Dproduct.test.businessDb.url=jdbc:mariadb://127.0.0.1:55441/product"), run);
        assertTrue(run.contains("-Dproduct.test.businessDb.user=product_other"), run);
        assertTrue(run.contains("dbms-drivers"), run);
    }

    /** A request without the connection fails before the tests start; it is never a run that skips them. */
    @ParameterizedTest
    @CsvSource({"businessDbTest, false", "businessDbTestPart1, true"})
    void theTestsOfTheDatabaseFailWithoutTheirConnection(String task, boolean parts) throws IOException {
        BuildResult result = build.fails(":database:clean", ":database:businessDbTest", "-Pproduct.test.parts=" + parts, "-Pproduct.test.businessDb.url=jdbc:postgresql://localhost/none");

        assertEquals(TaskOutcome.FAILED, GradleFixture.outcome(result, ":database:" + task));
        assertTrue(result.getOutput().contains("missing -Pproduct.test.businessDb.user, -Pproduct.test.businessDb.passwordFile"), result.getOutput());
        assertEquals(List.of(), results(task));
    }
}
