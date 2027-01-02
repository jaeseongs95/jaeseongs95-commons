// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Which database a task of a database module is given ({@link DatabaseTestsExtension}), in a real build with the property prefix {@code product}, where {@code databaseTest} is on lane 2. No test
 * and no database is run: a task prints the connection each test task has.
 *
 * <pre>
 * Case                        Input                                   databaseTest is given
 * the default                 none                                    the default URL and account of lane 2
 * another lane account        default.laneUser                        that account
 * a connection limit          test.database.connections               the limit, and still the default database
 * lane 1 named alone          the settings of lane 1                  lane 1
 * lane 2 named                the settings of lanes 1 and 2           lane 2
 * another product             -Pproduct.test.dbms                     also dbmsMigrationTest, with the product's server; no task of the separate tag
 * a product not listed        -Pproduct.test.dbms=absent              the build fails and names the listed ones
 * a product not described     a product without its URL               the build fails and names the property
 * </pre>
 */
@VeridgerKind("UNIT")
class DatabaseTestsSettingsBuildTest {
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
                rootProject.name = "database-fixture"
                include("store")
                """);
        build.write("gradle.properties", """
                group=example
                commons.propertyPrefix=product
                product.test.database.default.url=jdbc:postgresql://127.0.0.1:1/{account}
                product.test.database.default.user=first
                product.test.database.default.passwordFile=dev/test.pw
                product.test.dbms.products=mariadb,partial
                product.test.dbms.product.mariadb.driver=org.mariadb.jdbc:mariadb-java-client
                product.test.dbms.product.mariadb.url=jdbc:mariadb://127.0.0.1:1/product
                product.test.dbms.product.mariadb.user=other
                product.test.dbms.product.mariadb.passwordFile=dev/other.pw
                product.test.dbms.product.partial.driver=org.mariadb.jdbc:mariadb-java-client
                """);
        build.write("store/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.database-tests")
                }
                databaseTests {
                    lanes.put("databaseTest", 2)
                    migrationTestOnOtherProducts()
                }
                testSuites {
                    split("databaseTest", "exampleTest", "example") { }
                    part("databaseTestPart1") { }
                }
                val shown = listOf("databaseTest", "databaseTestPart1", "exampleTest", "dbmsMigrationTest").filter { it in tasks.names }.map { tasks.named<Test>(it).get() }
                tasks.register("show") {
                    val lines = shown.flatMap { task -> task.systemProperties.map { (name, value) -> "${task.name} $name=$value;" } }
                    doLast {
                        lines.forEach(::println)
                    }
                }
                """);
    }

    private String shown(String... arguments) {
        return build.succeeds(arguments).getOutput();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0932")
    void theDefaultDatabaseOfALaneHasTheAccountOfThatLane() {
        String output = shown(":store:show");

        assertTrue(output.contains("databaseTest product.test.database.url=jdbc:postgresql://127.0.0.1:1/first_l2;"), output);
        assertTrue(output.contains("databaseTest product.test.database.user=first_l2;"), output);
        assertTrue(output.contains("exampleTest product.test.database.user=first_l2;"), output);
        assertFalse(output.contains("dbmsMigrationTest "), output);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0933")
    void theAccountOfALaneFollowsTheStatedPattern() {
        String output = shown(":store:show", "-Pproduct.test.database.default.laneUser={user}-{lane}");

        assertTrue(output.contains("databaseTest product.test.database.user=first-2;"), output);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0934")
    void aLaneThatIsNotNamedIsLaneOneAndANamedOneIsItsOwn() {
        String[] one = {":store:show", "-Pproduct.test.database.url=jdbc:one", "-Pproduct.test.database.user=one", "-Pproduct.test.database.passwordFile=one.pw"};

        String alone = shown(one);
        assertTrue(alone.contains("databaseTest product.test.database.url=jdbc:one;"), alone);
        assertFalse(alone.contains("first"), "a default is mixed into a run that names its database: " + alone);

        String both = shown(one[0], one[1], one[2], one[3], "-Pproduct.test.database.lane2.url=jdbc:two", "-Pproduct.test.database.lane2.user=two",
                "-Pproduct.test.database.lane2.passwordFile=two.pw");
        assertTrue(both.contains("databaseTest product.test.database.url=jdbc:two;"), both);
        assertTrue(both.contains("databaseTest product.test.database.user=two;"), both);
        assertTrue(both.contains("exampleTest product.test.database.url=jdbc:two;"), both);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0935")
    void theMigrationsOfAnotherProductRunOnItsServerAndCompareWithTheDefaultDatabase() {
        String output = shown(":store:show", "-Pproduct.test.dbms=mariadb", "-Pproduct.test.dbms.url=jdbc:mariadb://elsewhere/db");

        assertTrue(output.contains("dbmsMigrationTest product.test.dbms=mariadb;"), output);
        assertTrue(output.contains("dbmsMigrationTest product.test.dbms.url=jdbc:mariadb://elsewhere/db;"), output);
        assertTrue(output.contains("dbmsMigrationTest product.test.dbms.user=other;"), output);
        assertTrue(output.contains("dbmsMigrationTest product.test.database.user=first;"), output);
        assertTrue(output.contains("databaseTest product.test.database.url=jdbc:mariadb://elsewhere/db;"), output);
        assertFalse(output.contains("exampleTest "), "the test of the default database has a task on another product: " + output);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0936")
    @CsvSource(delimiter = '|', textBlock = """
            absent  | -Pproduct.test.dbms is one of [mariadb, partial]
            partial | The database product partial needs the property product.test.dbms.product.partial.url.
            """)
    void aProductThatIsNotListedOrNotDescribedIsRefused(String product, String message) {
        BuildResult result = build.fails(":store:show", "-Pproduct.test.dbms=" + product);

        assertTrue(result.getOutput().contains(message), result.getOutput());
    }

    // TODO-CASE a relative driver path of a run is read from the root folder of the build, not from the folder of the module
    @Test
    void aRelativeDriverPathIsReadFromTheRootOfTheBuild() throws IOException {
        build.write("drivers/x.jar", "not read");

        String output = shown(":store:show", "-Pproduct.test.database.driverPath=drivers/x.jar");
        assertDriver(output, "databaseTest product.test.database.driverPath=");
        assertDriver(output, "exampleTest product.test.database.driverPath=");

        String other = shown(":store:show", "-Pproduct.test.dbms=mariadb", "-Pproduct.test.dbms.driverPath=drivers/x.jar");
        assertDriver(other, "databaseTest product.test.database.driverPath=");
        assertDriver(other, "dbmsMigrationTest product.test.dbms.driverPath=");
        assertDriver(shown(":store:show", "-Pproduct.test.dbms=mariadb", "-Pproduct.test.database.driverPath=drivers/x.jar"), "dbmsMigrationTest product.test.database.driverPath=");
    }

    private void assertDriver(String output, String start) throws IOException {
        String line = output.lines().filter(text -> text.startsWith(start)).findFirst().orElseThrow(() -> new AssertionError(start + " is not shown: " + output));
        Path driver = Path.of(line.substring(start.length(), line.lastIndexOf(';')));
        assertTrue(driver.isAbsolute(), line);
        assertTrue(Files.isSameFile(project.resolve("drivers/x.jar"), driver), line);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0937")
    void aPartOfASuiteInheritsItsSuitesLane() {
        String output = shown(":store:show", "-Pproduct.test.parts=true");

        assertTrue(output.contains("databaseTestPart1 product.test.database.user=first_l2;"), output);
    }

    // TODO-CASE a split that states its own lane has that lane and not the one of its suite
    @Test
    void aSplitThatStatesItsLaneKeepsIt() throws IOException {
        String script = Files.readString(project.resolve("store/build.gradle.kts"));
        build.write("store/build.gradle.kts", script.replace("lanes.put(\"databaseTest\", 2)", "lanes.put(\"databaseTest\", 2)\n    lanes.put(\"exampleTest\", 1)"));

        String output = shown(":store:show");

        assertTrue(output.contains("databaseTest product.test.database.user=first_l2;"), output);
        assertTrue(output.contains("exampleTest product.test.database.user=first;"), output);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0938")
    void aPartiallyConfiguredLaneFailsClosedInsteadOfFallingBackToLaneOne() {
        BuildResult result = build.fails(
                ":store:databaseTest",
                "-Pproduct.test.database.url=jdbc:one",
                "-Pproduct.test.database.user=one",
                "-Pproduct.test.database.passwordFile=one.pw",
                "-Pproduct.test.database.lane2.url=jdbc:two");

        assertTrue(result.getOutput().contains("missing -Pproduct.test.database.lane2.user, -Pproduct.test.database.lane2.passwordFile"), result.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0463")
    void theLimitOfTheConnectionsReachesEveryDatabaseTask() {
        assertFalse(shown(":store:show").contains("product.test.database.connections="));

        String output = shown(":store:show", "-Pproduct.test.database.connections=7");

        assertTrue(output.contains("databaseTest product.test.database.connections=7;"), output);
        assertTrue(output.contains("exampleTest product.test.database.connections=7;"), output);
        assertTrue(output.contains("databaseTest product.test.database.user=first_l2;"), "the limit alone names no database: " + output);

        String other = shown(":store:show", "-Pproduct.test.database.connections=7", "-Pproduct.test.dbms=mariadb");

        assertTrue(other.contains("dbmsMigrationTest product.test.database.connections=7;"), other);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0464")
    void theForksAndTasksOfADatabaseAreStatedByPropertiesAndDefaultToOne() throws IOException {
        build.write("store/build.gradle.kts", """
                plugins {
                    java
                    id("io.github.jaeseongs95.commons.database-tests")
                }
                val forks = tasks.named<Test>("databaseTest").get().maxParallelForks
                tasks.register("forks") {
                    val line = "forks $forks"
                    doLast { println(line) }
                }
                """);

        assertTrue(shown(":store:forks").contains("forks 1"));
        assertTrue(shown(":store:forks", "-Pproduct.test.database.maxParallelForks=3").contains("forks 3"));
        assertTrue(build.fails(":store:forks", "-Pproduct.test.database.maxParallelTasks=0").getOutput()
                .contains("product.test.database.maxParallelTasks must be a positive whole number, not '0'"));
    }
}
