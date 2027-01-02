// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.BuildTask;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Builds that use the modules as a consumer does: from the Maven repository that this build published them to, never from their sources. Each build is a folder under
 * {@code src/test/resources/consumer} with the shared settings file, run with Gradle TestKit.
 */
@VeridgerKind("E2E")
class ConsumerBuildTest {
    /** The deadline of a build: a build that is not finished by then is stuck. The first build of a checkout takes the time its downloads take. */
    private static final Duration DEADLINE = Duration.ofMinutes(15);

    /** The Gradle user home of these builds. It outlives a test run, so what one of them downloaded is there for the next. */
    private static final Path USER_HOME = Path.of("build", "test-kit").toAbsolutePath();

    private static final String COMMONS = "io.github.jaeseongs95.commons:";

    /** The start of a line of the consumer build published-dependencies: a module and one component it brings. */
    private static final String DEPENDENCY = "e2e.dependency=";

    @TempDir
    Path project;

    @Test
    @VeridgerCase("CF-TC-E2E-0001")
    void digestsAndCanonicalJsonFromThePublishedModules() throws IOException, URISyntaxException, NoSuchAlgorithmException {
        List<String> output = lines(build("base-json", "run"));

        String canonical = "{\"a\":\"x\",\"b\":2}";
        String canonicalDigest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        assertThat(output).contains(
                "e2e.digest=ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                "e2e.canonical=" + canonical,
                "e2e.canonical.digest=sha256:" + canonicalDigest);
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0002")
    void aSecretIsSealedStoredAndReadBack() throws IOException, URISyntaxException {
        List<String> output = lines(build("files-crypto", "run"));

        assertThat(output).contains("e2e.plaintext.in.file=false", "e2e.opened=correct horse");
        assertThat(project.resolve("files-crypto/work/token.sealed")).content().startsWith("v1.");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0003")
    void aChildJvmRunsAndItsOutputComesBack() throws IOException, URISyntaxException {
        List<String> output = lines(build("process", "run"));

        assertThat(output).contains("e2e.child.exit=7", "e2e.child.output=hello from the child");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0004")
    void aMigrationIsAppliedToH2AndRecordedAsSucceeded() throws IOException, URISyntaxException {
        List<String> output = lines(build("database-migration", "run"));

        assertThat(output).contains("e2e.applied=1", "e2e.applied.again=0", "e2e.note=migrated");
        assertThat(output).filteredOn(line -> line.startsWith("e2e.history=")).containsExactly("e2e.history=1 1 V1__create_note.sql SUCCEEDED");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0008")
    void indexDdlAndCommonSqlWorkFromThePublishedModules() throws IOException, URISyntaxException {
        List<String> output = lines(build("database-migration", "run"));

        assertThat(output).contains(
                "e2e.index.migrated=true",
                "e2e.index.created=true",
                "e2e.index.dropped=true",
                "e2e.commonSql.body=migrated",
                "e2e.commonSql.refused=true",
                "e2e.commonSql.leaked=false",
                "e2e.oracle.pos=SELECT INSTR(?, ?) FROM DUAL|[b, a]",
                "e2e.sqlserver.paged=SELECT id FROM app.note ORDER BY id ASC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0010")
    void extendedTypesDateCastScriptTranslatorAndTxWiringWorkEndToEnd() throws IOException, URISyntaxException {
        List<String> dbOutput = lines(build("database-migration", "run"));
        assertThat(dbOutput).contains(
                "e2e.sqlserver.dateCast=SELECT CAST(id AS INT), CAST(id AS DECIMAL(10, 2)), CAST('2026-12-31' AS DATE) FROM app.note WHERE id = 1",
                "e2e.oracle.dateCast=SELECT TRUNC(CAST(TIMESTAMP '2026-12-31 12:34:56' AS DATE)) FROM DUAL",
                "e2e.translator=CREATE TABLE t (d DATE, v VARCHAR(20));",
                "e2e.override.varchar=VARCHAR(32)");

        List<String> springOutput = lines(build("spring-server", "run"));
        assertThat(springOutput).contains(
                "e2e.txCheck.status=200",
                "e2e.txCheck.body=1|VARCHAR2(20 BYTE)|NUMERIC(10, 2)|DATE|RAW(16)|true",
                "e2e.guardedCheck.status=200",
                "e2e.guardedCheck.body=2|transactionManager");

        BuildResult pluginResult = build("gradle-plugin", "check");
        assertThat(outcome(pluginResult, ":verifyDatabaseTestsPlugin")).isEqualTo(TaskOutcome.SUCCESS);
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0009")
    void publishedArtifactsAcrossAllModulesContainNoProductSpecificMarkers() throws IOException {
        Path repoDir = Path.of(java.net.URI.create(Objects.requireNonNull(System.getProperty("commons.e2e.repository"))));
        String version = Objects.requireNonNull(System.getProperty("commons.e2e.version"));
        String published = publishedModules();
        assertThat(published).as("the published modules").isNotBlank();
        List<String> modules = List.of(published.split(","));
        for (String module : modules) {
            Path artifactDir = repoDir.resolve("io/github/jaeseongs95/commons/" + module + "/" + version);
            assertThat(artifactDir).as("published module dir for %s", module).isDirectory();
            try (var stream = Files.list(artifactDir)) {
                List<String> files = stream.map(Path::getFileName).map(Path::toString).toList();
                assertThat(files.stream().filter(name -> name.endsWith(".jar")).count())
                        .as("jar count for %s", module)
                        .isGreaterThanOrEqualTo(3);
                assertThat(files.stream().anyMatch(name -> name.endsWith(".pom")))
                        .as("pom present for %s", module)
                        .isTrue();
                assertThat(files.stream().anyMatch(name -> name.endsWith(".module")))
                        .as("module metadata present for %s", module)
                        .isTrue();
            }
        }
        List<Path> allFiles;
        try (Stream<Path> walk = Files.walk(repoDir)) {
            allFiles = walk.filter(Files::isRegularFile).sorted().toList();
        }
        int scannedJars = 0;
        int scannedMetadata = 0;
        for (Path file : allFiles) {
            String fileName = file.getFileName().toString();
            if (fileName.endsWith(".jar")) {
                scannedJars++;
                try (ZipFile zip = new ZipFile(file.toFile())) {
                    var entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        assertThat(entry.getName().toLowerCase(java.util.Locale.ROOT))
                                .as("no product-specific marker in entry name %s!%s", fileName, entry.getName())
                                .doesNotContain("veridger");
                        if (!entry.isDirectory()) {
                            try (var in = zip.getInputStream(entry)) {
                                String body = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1)
                                        .toLowerCase(java.util.Locale.ROOT);
                                assertThat(body)
                                        .as("no product-specific marker in entry body %s!%s", fileName, entry.getName())
                                        .doesNotContain("veridger");
                            }
                        }
                    }
                }
            } else if (fileName.endsWith(".pom") || fileName.endsWith(".module")) {
                scannedMetadata++;
                String text = Files.readString(file, StandardCharsets.UTF_8).toLowerCase(java.util.Locale.ROOT);
                assertThat(text)
                        .as("no product-specific marker in %s", file)
                        .doesNotContain("veridger");
            }
        }
        assertThat(scannedJars).isGreaterThanOrEqualTo(modules.size() * 3);
        assertThat(scannedMetadata).isGreaterThanOrEqualTo(modules.size() * 2);
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0005")
    void aSpringBootApplicationSendsSecurityHeadersAndRefusesALargeBody() throws IOException, URISyntaxException {
        List<String> output = lines(build("spring-server", "run"));

        assertThat(output).contains(
                "e2e.greeting.status=200", "e2e.greeting.body=Bonjour, e2e", "e2e.greeting.csp=default-src 'none'", "e2e.greeting.referrer=no-referrer",
                "e2e.small.status=200", "e2e.small.body={\"a\":1}", "e2e.small.refusal=none",
                "e2e.large.status=413", "e2e.large.refusal=BODY_TOO_LARGE", "e2e.large.csp=default-src 'none'",
                "e2e.chunked.status=413", "e2e.chunked.refusal=BODY_TOO_LARGE");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0006")
    void aTestOfTheConsumerUsesThePublishedTestSupport() throws IOException, URISyntaxException {
        BuildResult result = build("test-support", "test");

        assertThat(outcome(result, ":test")).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(project.resolve("test-support/build/test-results/test/TEST-e2e.ConsumerTest.xml")).content()
                .contains("tests=\"1\" skipped=\"0\" failures=\"0\" errors=\"0\"", "awaitsWhatAnotherThreadWrites");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0007")
    void aPublishedGradlePluginIsAppliedByItsId() throws IOException, URISyntaxException {
        BuildResult result = build("gradle-plugin", "check");

        // The task exists only where the plugin was applied, and check runs it because the plugin put it there.
        assertThat(outcome(result, ":verifyRequestedPoms")).isEqualTo(TaskOutcome.SUCCESS);
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0012")
    void aFolderAndAFileOnlyTheirOwnerReaches() throws IOException, URISyntaxException {
        List<String> output = lines(build("secure-files", "run"));

        assertThat(output).contains("e2e.folder.exposures=[]", "e2e.file.exposures=[]", "e2e.inheritance.blocked=true");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0013")
    void aStandInOnTheLoopbackIsAskedWithinBoundsAndAtACheckedAddress() throws IOException, URISyntaxException {
        List<String> output = lines(build("http", "run"));

        assertThat(output).contains("e2e.download=hello from the stand-in", "e2e.download.bounded=true",
                "e2e.pinned.status=200", "e2e.pinned.body=hello from the stand-in");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0014")
    void aDatabaseTestWithoutADatabaseFailsAndNamesTheMissingSetting() throws IOException, URISyntaxException {
        GradleRunner runner = copyConsumer("test-database", "test");

        assertTimeoutPreemptively(DEADLINE, runner::buildAndFail, "the build test-database did not finish");

        assertThat(project.resolve("test-database/build/test-results/test/TEST-e2e.LeaseTest.xml")).content()
                .contains("tests=\"1\" skipped=\"0\" failures=\"1\" errors=\"0\"", "The test database is not configured: e2e.nodatabase.url");
        // The same published module leases a database that needs no server.
        assertThat(project.resolve("test-database/build/test-results/test/TEST-e2e.MemoryTest.xml")).content()
                .contains("tests=\"1\" skipped=\"0\" failures=\"0\" errors=\"0\"");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0015")
    void aPublishedSourceRuleTellsAPassingSourceFromAViolatingOne() throws IOException, URISyntaxException {
        List<String> output = lines(build("test-rules", "run"));

        assertThat(output).contains("e2e.rule.passing=0", "e2e.rule.violating=1");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0016")
    void theBrowserSupportResolvesAndCompilesWithoutABrowser() throws IOException, URISyntaxException {
        List<String> output = lines(build("test-browser", "run"));

        assertThat(output).contains("e2e.browser.places=1", "e2e.browser.extension=TestBrowser");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0017")
    void eachModuleBringsOnlyWhatItMeansTo() throws IOException, URISyntaxException {
        String modules = "-PcommonsModules=" + publishedModules();

        Map<String, List<String>> byMetadata = dependencies(build("published-dependencies", "printDependencies", modules));
        Map<String, List<String>> byPom = dependencies(build("published-dependencies", "printDependencies", modules, "-PfromPom=true"));

        assertThat(byMetadata.keySet()).containsExactlyInAnyOrder(publishedModules().split(","));
        assertThat(byPom.keySet()).containsExactlyInAnyOrderElementsOf(byMetadata.keySet());
        assertThat(byMetadata.get("commons-base")).noneMatch(component -> component.contains("jackson"));
        // The constraints on test results compile against the validation API and bring none of it at run time.
        assertThat(byMetadata.get("commons-test-report")).anyMatch(component -> component.startsWith(COMMONS + "commons-base:"))
                .noneMatch(component -> component.contains("jackson") || component.startsWith("org.springframework") || component.startsWith("jakarta."));
        // A POM has no place for a dependency of compiling alone, so the annotations of Jackson are listed there; the library itself is not.
        assertThat(byPom.get("commons-base")).noneMatch(component -> component.contains("jackson-core") || component.contains("jackson-databind"));
        for (Map<String, List<String>> brought : List.of(byMetadata, byPom)) {
            assertThat(brought.get("commons-test")).anyMatch(component -> component.startsWith(COMMONS + "commons-base:"))
                    .noneMatch(component -> component.startsWith("org.springframework") || component.startsWith(COMMONS + "commons-database:")
                            || component.startsWith(COMMONS + "commons-migration:") || component.startsWith(COMMONS + "commons-test-database:")
                            || component.startsWith("com.zaxxer:") || component.startsWith("com.h2database:") || component.startsWith("org.postgresql:"));
            assertThat(brought.get("commons-spring")).anyMatch(component -> component.startsWith("org.springframework:spring-context:"))
                    .noneMatch(component -> component.startsWith(COMMONS + "commons-database:") || component.startsWith(COMMONS + "commons-spring-database:")
                            || component.startsWith(COMMONS + "commons-migration:") || component.startsWith("org.springframework:spring-jdbc:")
                            || component.startsWith("org.springframework:spring-tx:") || component.startsWith("org.springframework.data:")
                            || component.startsWith("com.zaxxer:") || component.startsWith("org.springframework:spring-web")
                            || component.startsWith("jakarta.servlet:"));
        }
    }

    // TODO-CASE An application with spring-web and without Web MVC or the servlet API uses the addresses of commons-spring.
    @Test
    void theWebAddressesWorkWithoutWebMvc() throws IOException, URISyntaxException {
        List<String> output = lines(build("spring-web-plain", "run"));

        assertThat(output).contains("e2e.address=/items?q=a%20b", "e2e.read=a b", "e2e.webmvc=false", "e2e.servlet=false");
    }

    // TODO-CASE A program of one command runs on the published command line module and refuses a secret on the line.
    @Test
    void aCommandRunsWithoutAnApplication() throws IOException, URISyntaxException {
        List<String> output = lines(build("cli", "run"));

        assertThat(output).contains("e2e.cli.operands=[world]",
                "e2e.cli.exit=0",
                "e2e.cli.refused=2",
                "e2e.cli.warned=true",
                "e2e.cli.leaked=false");
        assertThat(output).noneMatch(line -> line.contains("hidden-value"));
    }

    // TODO-CASE The published install module renders a service unit and waits until a check passes.
    @Test
    void aServiceUnitIsRenderedAndReadinessAwaited() throws IOException, URISyntaxException {
        List<String> output = lines(build("install", "run"));

        assertThat(output).contains("e2e.unit.exec=true",
                "e2e.ready.asked=2");
    }

    // TODO-CASE A client uses the MCP module without Spring Web MVC or the servlet API.
    @Test
    void theMcpClientPartsWorkWithoutAWebStack() throws IOException, URISyntaxException {
        List<String> output = lines(build("mcp", "run"));

        assertThat(output).contains("e2e.namespace=app_get",
                "e2e.schema.open=false",
                "e2e.webmvc=false",
                "e2e.servlet=false");
    }

    // TODO-CASE An access token is verified with the published OAuth module and refused for another audience.
    @Test
    void anAccessTokenIsVerified() throws IOException, URISyntaxException {
        List<String> output = lines(build("oauth", "run"));

        assertThat(output).contains("e2e.token.key=k1",
                "e2e.token.other=false");
    }

    // TODO-CASE A resident program claims its instance, publishes and withdraws its address and renders its sign-in entry.
    @Test
    void aResidentProgramPublishesItsAddress() throws IOException, URISyntaxException {
        List<String> output = lines(build("resident", "run"));

        assertThat(output).contains("e2e.resident.published=true",
                "e2e.resident.withdrawn=true",
                "e2e.resident.unit=true");
    }

    // TODO-CASE A file is written to the published segment store, finished and read back.
    @Test
    void aSegmentedFileIsWrittenAndReadBack() throws IOException, URISyntaxException {
        List<String> output = lines(build("segment-store", "run"));

        assertThat(output).contains("e2e.segment=e2e segment");
    }

    // TODO-CASE The tests of a Java source are found with the published reader.
    @Test
    void theTestsOfASourceAreFound() throws IOException, URISyntaxException {
        List<String> output = lines(build("java-source", "run"));

        assertThat(output).contains("e2e.tests=[sample.SampleTest.adds()]");
    }

    // TODO-CASE Test and coverage reports are read without the validation API.
    @Test
    void testReportsAreRead() throws IOException, URISyntaxException {
        List<String> output = lines(build("test-report", "run"));

        assertThat(output).contains("e2e.junit=[PASS, FAIL]",
                "e2e.coverage=1/2",
                "e2e.validation=false");
    }

    // TODO-CASE Spring test tools that need no web stack are used without one.
    @Test
    void theSpringTestToolsWorkWithoutWebMvc() throws IOException, URISyntaxException {
        List<String> output = lines(build("test-spring", "run"));

        assertThat(output).contains("e2e.paths=/login",
                "e2e.failure=true",
                "e2e.webmvc=false");
    }

    // TODO-CASE A build with the published test plugins runs its suites and its tag split and reports their coverage together.
    @Test
    void theSuitesOfABuildAreRunAndTheirCoverageAddedUp() throws IOException, URISyntaxException {
        BuildResult result = build("test-suites", "check", "jacocoAggregateReport");

        assertThat(List.of(outcome(result, ":test"), outcome(result, ":slowTest"), outcome(result, ":integrationTest"), outcome(result, ":jacocoAggregateReport")))
                .containsOnly(TaskOutcome.SUCCESS);
        assertThat(lines(result)).contains("e2e.aggregate.covered=true");
        // A task succeeds whichever tests it ran, so the reports say which ones the tag split gave to each.
        Path results = project.resolve("test-suites/build/test-results");
        assertThat(results.resolve("test/TEST-e2e.GreetingTest.xml")).exists();
        assertThat(results.resolve("test/TEST-e2e.SlowGreetingTest.xml")).doesNotExist();
        assertThat(results.resolve("slowTest/TEST-e2e.SlowGreetingTest.xml")).exists();
        assertThat(results.resolve("slowTest/TEST-e2e.GreetingTest.xml")).doesNotExist();
        assertThat(results.resolve("integrationTest/TEST-e2e.GreetingIntegrationTest.xml")).exists();
    }

    /** The modules this build published, comma separated, as the test task states them. */
    private static String publishedModules() {
        return Objects.requireNonNull(System.getProperty("commons.e2e.modules"), "commons.e2e.modules is set by the test task");
    }

    private static Map<String, List<String>> dependencies(BuildResult result) {
        return lines(result).stream().filter(line -> line.startsWith(DEPENDENCY)).map(line -> line.substring(DEPENDENCY.length()).split(" ", 2))
                .collect(Collectors.groupingBy(parts -> parts[0], Collectors.mapping(parts -> parts[1], Collectors.toList())));
    }

    /** Copies the consumer build of this name into a fresh folder and runs a task of it, which must succeed. */
    private BuildResult build(String consumer, String task, String... more) throws IOException, URISyntaxException {
        GradleRunner runner = copyConsumer(consumer, task, more);
        return assertTimeoutPreemptively(DEADLINE, runner::build, "the build " + consumer + " did not finish");
    }

    /** Copies the consumer build of this name into a fresh folder and prepares a run of a task of it. */
    private GradleRunner copyConsumer(String consumer, String task, String... more) throws IOException, URISyntaxException {
        Path consumerDir = project.resolve(consumer);
        if (Files.exists(consumerDir)) {
            consumerDir = Files.createTempDirectory(project, consumer + "-");
        } else {
            Files.createDirectories(consumerDir);
        }
        URL resource = Objects.requireNonNull(ConsumerBuildTest.class.getResource("/consumer/settings.gradle.kts"), "the consumer builds are not on the class path");
        Path consumers = Path.of(resource.toURI()).getParent();
        Files.copy(consumers.resolve("settings.gradle.kts"), consumerDir.resolve("settings.gradle.kts"));
        copy(consumers.resolve(consumer), consumerDir);

        List<String> arguments = new ArrayList<>(List.of(task,
                property("commonsRepository", "commons.e2e.repository"),
                property("commonsVersion", "commons.e2e.version"),
                property("springBootVersion", "commons.e2e.springBootVersion"),
                "--console=plain", "--no-watch-fs", "--stacktrace"));
        arguments.addAll(List.of(more));
        return GradleRunner.create().withProjectDir(consumerDir.toFile()).withTestKitDir(USER_HOME.toFile()).withArguments(arguments);
    }

    private static String property(String gradleProperty, String systemProperty) {
        return "-P" + gradleProperty + "=" + Objects.requireNonNull(System.getProperty(systemProperty), systemProperty + " is set by the test task");
    }

    private static void copy(Path from, Path to) throws IOException {
        List<Path> sources;
        try (Stream<Path> walk = Files.walk(from)) {
            sources = walk.filter(Files::isRegularFile).toList();
        }
        for (Path source : sources) {
            Path target = to.resolve(from.relativize(source).toString());
            Files.createDirectories(target.getParent());
            Files.copy(source, target);
        }
    }

    private static List<String> lines(BuildResult result) {
        return result.getOutput().lines().toList();
    }

    private static TaskOutcome outcome(BuildResult result, String task) {
        BuildTask ran = result.task(task);
        return Objects.requireNonNull(ran, () -> task + " did not run: " + result.getOutput()).getOutcome();
    }
}
