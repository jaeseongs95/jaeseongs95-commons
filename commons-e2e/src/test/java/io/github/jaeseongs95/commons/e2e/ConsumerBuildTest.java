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
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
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
        assertThat(project.resolve("work/token.sealed")).content().startsWith("v1.");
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
    @VeridgerCase("CF-TC-E2E-0009")
    void publishedCommonsTestArtifactsContainNoProductSpecificMarkers() throws IOException {
        Path repoDir = Path.of(java.net.URI.create(Objects.requireNonNull(System.getProperty("commons.e2e.repository"))));
        String version = Objects.requireNonNull(System.getProperty("commons.e2e.version"));
        Path artifactDir = repoDir.resolve("io/github/jaeseongs95/commons/commons-test/" + version);
        assertThat(artifactDir).isDirectory();
        List<Path> jars;
        try (var stream = Files.list(artifactDir)) {
            jars = stream
                    .filter(path -> path.getFileName().toString().endsWith(".jar"))
                    .sorted()
                    .toList();
        }
        assertThat(jars).hasSizeGreaterThanOrEqualTo(3);
        for (Path jar : jars) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                List<String> offending = zip.stream()
                        .map(ZipEntry::getName)
                        .filter(name -> name.toLowerCase(java.util.Locale.ROOT).contains("veridger"))
                        .toList();
                assertThat(offending).as("no product-specific markers in %s", jar.getFileName()).isEmpty();
            }
        }
        try (var stream = Files.list(artifactDir)) {
            List<Path> metadataFiles = stream
                    .filter(path -> {
                        String name = path.getFileName().toString();
                        return name.endsWith(".pom") || name.endsWith(".module");
                    })
                    .sorted()
                    .toList();
            assertThat(metadataFiles).hasSizeGreaterThanOrEqualTo(2);
            for (Path meta : metadataFiles) {
                assertThat(Files.readString(meta).toLowerCase(java.util.Locale.ROOT))
                        .as("no product-specific markers in %s", meta.getFileName())
                        .doesNotContain("veridger");
            }
        }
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
        assertThat(project.resolve("build/test-results/test/TEST-e2e.ConsumerTest.xml")).content()
                .contains("tests=\"1\" skipped=\"0\" failures=\"0\" errors=\"0\"", "awaitsWhatAnotherThreadWrites");
    }

    @Test
    @VeridgerCase("CF-TC-E2E-0007")
    void aPublishedGradlePluginIsAppliedByItsId() throws IOException, URISyntaxException {
        BuildResult result = build("gradle-plugin", "check");

        // The task exists only where the plugin was applied, and check runs it because the plugin put it there.
        assertThat(outcome(result, ":verifyRequestedPoms")).isEqualTo(TaskOutcome.SUCCESS);
    }

    /** Copies the consumer build of this name into the test folder and runs a task of it, which must succeed. */
    private BuildResult build(String consumer, String task) throws IOException, URISyntaxException {
        URL resource = Objects.requireNonNull(ConsumerBuildTest.class.getResource("/consumer/settings.gradle.kts"), "the consumer builds are not on the class path");
        Path consumers = Path.of(resource.toURI()).getParent();
        Files.copy(consumers.resolve("settings.gradle.kts"), project.resolve("settings.gradle.kts"));
        copy(consumers.resolve(consumer), project);

        List<String> arguments = List.of(task,
                property("commonsRepository", "commons.e2e.repository"),
                property("commonsVersion", "commons.e2e.version"),
                property("springBootVersion", "commons.e2e.springBootVersion"),
                "--console=plain", "--no-watch-fs", "--stacktrace");
        GradleRunner runner = GradleRunner.create().withProjectDir(project.toFile()).withTestKitDir(USER_HOME.toFile()).withArguments(arguments);
        return assertTimeoutPreemptively(DEADLINE, runner::build, "the build " + consumer + " did not finish");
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
