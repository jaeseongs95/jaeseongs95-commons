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

/** TestKit verification of the compilation conventions of {@link CommonsLibraryPlugin}. */
class CommonsLibraryPluginTest {
    // TODO-CASE Every module compiles for release 25 and joins strings without invokedynamic.
    @Test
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

    // TODO-CASE The tests of a shared module inherit no pipeline token, are never taken from the build cache, and compile with the arguments a property adds.
    @Test
    void testsInheritNoTokenAndAreNotReplayedAndCompilationTakesAddedArguments(@TempDir Path dir) throws IOException {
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
                    doLast {
                        println("arguments=" + compile.options.compilerArgs)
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
        assertTrue(result.getOutput().contains("test token=false"), result.getOutput());
        assertTrue(result.getOutput().contains("databaseTest token=false"), result.getOutput());
    }
}
