// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * {@code verifyRequestedPoms} in a real build with dependency verification: one library whose version 1.0 a constraint pushes aside for 2.0, both in a repository of the fixture. The
 * verification metadata lists the modules of the fixture only; the plugins on the class path of the run are files and are not verified. The graph alone downloads no POM of 1.0, so only the task makes
 * the build check it.
 *
 * <pre>
 * Case                               Verification metadata lists     Build
 * resolving the graph                lib 2.0                         succeeds: 1.0 is not downloaded
 * verifyRequestedPoms                lib 2.0                         fails and names lib-1.0.pom
 * verifyRequestedPoms                lib 2.0 and the POM of 1.0      succeeds
 * </pre>
 */
@VeridgerKind("CLI")
class VerifyRequestedPomsBuildTest {
    private static final String METADATA = "gradle/verification-metadata.xml";

    @TempDir
    Path project;

    private GradleFixture build;

    @BeforeEach
    void writeTheBuild() throws IOException {
        build = new GradleFixture(project);
        build.write("settings.gradle.kts", """
                dependencyResolutionManagement {
                    repositories {
                        maven { url = uri("repository") }
                        mavenCentral()
                    }
                }
                rootProject.name = "requested-poms-fixture"
                """);
        build.write("build.gradle.kts", """
                plugins {
                    `java-library`
                    id("io.github.jaeseongs95.commons.requested-poms")
                }
                dependencies {
                    implementation("fixture.requested:lib:1.0")
                    constraints {
                        implementation("fixture.requested:lib:2.0")
                    }
                }
                """);
        for (String version : List.of("1.0", "2.0")) {
            build.write("repository/fixture/requested/lib/" + version + "/lib-" + version + ".pom", pom(version));
            build.write("repository/fixture/requested/lib/" + version + "/lib-" + version + ".jar", jar(version));
        }
    }

    private static String pom(String version) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>fixture.requested</groupId>
                  <artifactId>lib</artifactId>
                  <version>VERSION</version>
                </project>
                """.replace("VERSION", version);
    }

    private static String jar(String version) {
        return "jar " + version;
    }

    private static String artifact(String file, String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return "<artifact name=\"" + file + "\"><sha256 value=\"" + HexFormat.of().formatHex(digest) + "\" origin=\"fixture\"/></artifact>";
        } catch (NoSuchAlgorithmException absent) {
            throw new IllegalStateException(absent);
        }
    }

    /** Metadata with lib 2.0 and, when asked, the POM of lib 1.0. */
    private void verification(boolean listsThePushedAsidePom) throws IOException {
        String components = "<component group=\"fixture.requested\" name=\"lib\" version=\"2.0\">" + artifact("lib-2.0.pom", pom("2.0")) + artifact("lib-2.0.jar", jar("2.0"))
                + "</component>\n";
        if (listsThePushedAsidePom) {
            components += "<component group=\"fixture.requested\" name=\"lib\" version=\"1.0\">" + artifact("lib-1.0.pom", pom("1.0")) + "</component>\n";
        }
        build.write(METADATA, "<verification-metadata><configuration><verify-metadata>true</verify-metadata><verify-signatures>false</verify-signatures></configuration>"
                + "<components>\n" + components + "</components></verification-metadata>\n");
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0059")
    void theGraphAloneDoesNotCheckThePomOfThePushedAsideVersion() throws IOException {
        verification(false);

        build.succeeds("dependencies", "--configuration", "runtimeClasspath");
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0060")
    void thePomOfThePushedAsideVersionIsVerified() throws IOException {
        verification(false);

        BuildResult refused = build.fails("verifyRequestedPoms", "--configuration-cache");

        assertTrue(refused.getOutput().contains("lib-1.0.pom") && refused.getOutput().contains("erification"), refused.getOutput());

        verification(true);

        BuildResult accepted = build.succeeds("verifyRequestedPoms", "--configuration-cache");

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(accepted, ":verifyRequestedPoms"));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0061")
    void thePomIsVerifiedWithoutTheConfigurationCacheToo() throws IOException {
        verification(false);

        BuildResult refused = build.fails("verifyRequestedPoms");

        assertTrue(refused.getOutput().contains("lib-1.0.pom"), refused.getOutput());

        verification(true);

        assertEquals(TaskOutcome.SUCCESS, GradleFixture.outcome(build.succeeds("verifyRequestedPoms"), ":verifyRequestedPoms"));
    }
}
