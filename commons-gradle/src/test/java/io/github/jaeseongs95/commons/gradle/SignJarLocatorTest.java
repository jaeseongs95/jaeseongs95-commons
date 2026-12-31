// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.UnknownDomainObjectException;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Capability detection for {@code jarsigner} and configurable {@link JavaConventionsPlugin} defaults. */
@VeridgerKind("UNIT")
class SignJarLocatorTest {
    @TempDir
    Path folder;

    @Test
    @VeridgerCase("CF-TC-UNIT-0033")
    void detectsPlainAndExeJarsignerAndRejectsMissingExecutable() throws IOException {
        Path plainBin = Files.createDirectory(folder.resolve("plain-bin"));
        Path plain = Files.createFile(plainBin.resolve("jarsigner"));
        assertEquals(plain.toAbsolutePath().normalize().toString(), SignJarTask.jarsigner(plainBin));

        Path exeBin = Files.createDirectory(folder.resolve("exe-bin"));
        Path exe = Files.createFile(exeBin.resolve("jarsigner.exe"));
        assertEquals(exe.toAbsolutePath().normalize().toString(), SignJarTask.jarsigner(exeBin));

        Path emptyBin = Files.createDirectory(folder.resolve("empty-bin"));
        IllegalStateException missing = assertThrows(IllegalStateException.class, () -> SignJarTask.jarsigner(emptyBin));
        assertTrue(missing.getMessage().contains("no jarsigner program found"), missing.getMessage());

        assertTrue(Files.isRegularFile(Path.of(SignJarTask.jarsigner())));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0033")
    void javaConventionsDefaultsAndValidatesJavaVersionAndCatalogName() throws IOException {
        Project defaultProject = ProjectBuilder.builder().withProjectDir(Files.createDirectory(folder.resolve("default")).toFile()).build();
        assertEquals(25, JavaConventionsPlugin.javaVersion(defaultProject));

        Path customDir = Files.createDirectory(folder.resolve("custom"));
        Files.writeString(customDir.resolve("gradle.properties"), "commons.java.version=21\n");
        Project customVersion = ProjectBuilder.builder().withProjectDir(customDir.toFile()).build();
        assertEquals(21, JavaConventionsPlugin.javaVersion(customVersion));

        Path invalidDir = Files.createDirectory(folder.resolve("invalid"));
        Files.writeString(invalidDir.resolve("gradle.properties"), "commons.java.version=zero\n");
        Project invalidVersion = ProjectBuilder.builder().withProjectDir(invalidDir.toFile()).build();
        assertThrows(GradleException.class, () -> JavaConventionsPlugin.javaVersion(invalidVersion));

        Path negativeDir = Files.createDirectory(folder.resolve("negative"));
        Files.writeString(negativeDir.resolve("gradle.properties"), "commons.java.version=-1\n");
        Project negativeVersion = ProjectBuilder.builder().withProjectDir(negativeDir.toFile()).build();
        assertThrows(GradleException.class, () -> JavaConventionsPlugin.javaVersion(negativeVersion));

        Path catalogDir = Files.createDirectory(folder.resolve("catalog"));
        Files.writeString(catalogDir.resolve("gradle.properties"), "commons.java.versionCatalog=customLibs\n");
        Project catalogProject = ProjectBuilder.builder().withProjectDir(catalogDir.toFile()).build();
        assertThrows(UnknownDomainObjectException.class, () -> JavaConventionsPlugin.catalog(catalogProject));
    }
}
