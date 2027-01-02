// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** TestKit verification of the compilation conventions of {@link CommonsLibraryPlugin}. */
@VeridgerKind("INT")
class CommonsLibraryPluginTest {
    @Test
    @VeridgerCase("CF-TC-INT-0066")
    void compilesForRelease25WithInlineStringConcatenation(@TempDir Path dir) throws IOException {
        // The catalog of this repository: the plugin reads its libraries by alias.
        String catalog = Path.of("..", "gradle", "libs.versions.toml").toAbsolutePath().normalize().toUri().toString();
        Files.writeString(dir.resolve("settings.gradle.kts"),
                """
                dependencyResolutionManagement {
                    versionCatalogs {
                        create("libs") { from(files(java.net.URI("%s"))) }
                    }
                }
                rootProject.name = "consumer"
                """.formatted(catalog));
        Files.writeString(dir.resolve("build.gradle.kts"),
                """
                plugins {
                    id("io.github.jaeseongs95.commons.library")
                }
                tasks.register("printCompilation") {
                    val compile = tasks.named<JavaCompile>("compileJava").get()
                    doLast {
                        println("release=" + compile.options.release.get())
                        println("arguments=" + compile.options.compilerArgs)
                    }
                }
                """);
        BuildResult result = GradleRunner.create()
                .withProjectDir(dir.toFile())
                .withPluginClasspath()
                .withArguments("printCompilation")
                .build();
        assertTrue(result.getOutput().contains("release=25"), result.getOutput());
        assertTrue(result.getOutput().contains("-XDstringConcat=inline"), result.getOutput());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0067")
    void testsRunIsolatedWithoutTokensAndCompilationTakesAddedArguments(@TempDir Path dir) throws IOException {
        String catalog = Path.of("..", "gradle", "libs.versions.toml").toAbsolutePath().normalize().toUri().toString();
        Files.writeString(dir.resolve("settings.gradle.kts"),
                """
                dependencyResolutionManagement {
                    versionCatalogs {
                        create("libs") { from(files(java.net.URI("%s"))) }
                    }
                }
                rootProject.name = "consumer"
                """.formatted(catalog));
        Files.writeString(dir.resolve("gradle.properties"), "commons.java.compilerArgs=-Xdoclint:none  -Xmaxwarns=7\n");
        Files.writeString(dir.resolve("build.gradle.kts"),
                """
                plugins {
                    id("io.github.jaeseongs95.commons.library")
                }
                tasks.register("printConventions") {
                    val compile = tasks.named<JavaCompile>("compileJava").get()
                    val tests = listOf("test", "databaseTest").map { tasks.named<Test>(it).get() }
                    // The plugin that isolates every test task and keeps its result out of the build cache (TestIsolationPlugin; commons-gradle tests what it does).
                    val isolation = plugins.hasPlugin(io.github.jaeseongs95.commons.gradle.TestIsolationPlugin::class.java)
                    doLast {
                        println("arguments=" + compile.options.compilerArgs)
                        println("isolation=" + isolation)
                        tests.forEach { println(it.name + " isolated=" + it.environment["HOME"].toString().replace('\\\\', '/').endsWith("build/isolated/" + it.name + "/home")) }
                        tests.forEach { println(it.name + " token=" + it.environment.keys.any { name -> name.equals("GITHUB_TOKEN", true) }) }
                    }
                }
                """);
        var environment = new java.util.HashMap<>(System.getenv());
        environment.put("GITHUB_TOKEN", "not-a-token");
        BuildResult result = GradleRunner.create()
                .withProjectDir(dir.toFile())
                .withPluginClasspath()
                .withEnvironment(environment)
                .withArguments("printConventions")
                .build();
        assertTrue(result.getOutput().contains("-Xdoclint:none, -Xmaxwarns=7"), result.getOutput());
        assertTrue(result.getOutput().contains("isolation=true"), result.getOutput());
        assertTrue(result.getOutput().contains("test isolated=true"), result.getOutput());
        assertTrue(result.getOutput().contains("databaseTest isolated=true"), result.getOutput());
        assertTrue(result.getOutput().contains("test token=false"), result.getOutput());
        assertTrue(result.getOutput().contains("databaseTest token=false"), result.getOutput());
    }
}
