// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * What CheckManagedVersionsTask reads from a project whose repository is a folder with a BOM ({@code example:bom}), a BOM it imports ({@code example:imported}) and three libraries: one that each
 * BOM manages and one, of the group of a managed one, that none does.
 */
@VeridgerKind("UNIT")
class CheckManagedVersionsTaskTest {
    @TempDir
    Path folder;

    /**
     * Shared Gradle user home for {@link ProjectBuilder} projects so open cache files do not leave orphaned temporary directories in the OS temp folder.
     */
    private static final Path GRADLE_USER_HOME = Path.of(System.getProperty("commons.test.projectBuilderUserHome", "build/tmp/project-builder-home")).toAbsolutePath();

    private Project project;

    @BeforeEach
    void repositoryAndProject() throws IOException {
        pom("example", "imported", "<packaging>pom</packaging>" + managing(managed("other", "deep", "")));
        pom("example", "bom", "<packaging>pom</packaging>" + managing(managed("example", "library", "") + managed("example", "imported", "<type>pom</type><scope>import</scope>")));
        pom("example", "library", "");
        pom("other", "deep", "");
        pom("other", "unmanaged", "");
        project = ProjectBuilder.builder().withProjectDir(Files.createDirectory(folder.resolve("project")).toFile())
                .withGradleUserHomeDir(GRADLE_USER_HOME.toFile()).build();
        project.getPluginManager().apply("java-library");
        project.getRepositories().maven(repository -> repository.setUrl(folder.resolve("repository").toUri()));
        project.getDependencies().add("implementation", project.getDependencies().platform("example:bom:1"));
    }

    private Set<String> managed() {
        return CheckManagedVersionsTask.managed(List.of(project.getConfigurations().getByName("runtimeClasspath").getIncoming().getResolutionResult().getRootComponent().get()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0927")
    void theLibrariesOfABomAndOfTheBomsItImportsAreManagedAndNoOtherOfTheirGroups() {
        List.of("example:library", "other:deep", "other:unmanaged:1").forEach(library -> project.getDependencies().add("implementation", library));

        assertEquals(Set.of("example:library", "other:deep"), managed());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0928")
    void aDependencyWithAVersionIsReadWithItsReasonAndAPlatformIsNot() {
        project.getDependencies().add("implementation", "example:library:1");
        project.getDependencies().getConstraints().add("runtimeOnly", "other:deep:2", constraint -> constraint.because("CVE-2025-48924: fixed in 2"));
        project.getDependencies().add("testImplementation", "other:unmanaged");

        assertEquals(Map.of("example:library:1", "", "other:deep:2", "CVE-2025-48924: fixed in 2"), CheckManagedVersionsTask.declaredVersions(project.getConfigurations()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0929")
    void onlyAManagedLibraryWhoseVersionNamesNoCveIsAProblem() {
        Map<String, String> declared = Map.of("example:library:1", "", "example:named:1", "newer than the BOM's", "other:deep:2", "CVE-2025-48924: fixed in 2", "other:unmanaged:1", "");

        assertEquals(List.of("example:library:1", "example:named:1"), CheckManagedVersionsTask.problems(declared, Set.of("example:library", "example:named", "other:deep")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0930")
    void richVersionConstraintsOnDependenciesAndConstraintsAreDetected() {
        ExternalModuleDependency preferred = (ExternalModuleDependency) project.getDependencies().create("example:library");
        preferred.version(v -> v.prefer("1.0"));
        project.getDependencies().add("implementation", preferred);

        ExternalModuleDependency strict = (ExternalModuleDependency) project.getDependencies().create("other:deep");
        strict.version(v -> v.strictly("2.0"));
        project.getDependencies().add("runtimeOnly", strict);

        project.getDependencies().getConstraints().add("implementation", "example:rejected", constraint -> constraint.version(v -> v.reject("0.9")));

        Map<String, String> declared = CheckManagedVersionsTask.declaredVersions(project.getConfigurations());
        assertEquals("", declared.get("example:library:prefer=1.0"));
        assertEquals("", declared.get("other:deep:strict=2.0"));
        assertEquals("", declared.get("example:rejected:reject=0.9"));
        assertEquals(
                List.of("example:library:prefer=1.0", "example:rejected:reject=0.9", "other:deep:strict=2.0"),
                CheckManagedVersionsTask.problems(declared, Set.of("example:library", "other:deep", "example:rejected")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0931")
    void nonCveReasonWinsOverCveReasonWhenSameDependencyIsDeclaredInMultipleConfigurations() {
        project.getDependencies().getConstraints().add("implementation", "other:deep:2", constraint -> constraint.because("CVE-2026-1234"));
        project.getDependencies().getConstraints().add("runtimeOnly", "other:deep:2", constraint -> constraint.because("temporary bump"));

        Map<String, String> declared = CheckManagedVersionsTask.declaredVersions(project.getConfigurations());
        assertEquals("temporary bump", declared.get("other:deep:2"));
        assertEquals(List.of("other:deep:2"), CheckManagedVersionsTask.problems(declared, Set.of("other:deep")));
    }

    private void pom(String group, String name, String content) throws IOException {
        Path file = folder.resolve("repository").resolve(group).resolve(name).resolve("1").resolve(name + "-1.pom");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "<project><modelVersion>4.0.0</modelVersion><groupId>" + group + "</groupId><artifactId>" + name + "</artifactId><version>1</version>" + content + "</project>");
    }

    private static String managing(String dependencies) {
        return "<dependencyManagement><dependencies>" + dependencies + "</dependencies></dependencyManagement>";
    }

    private static String managed(String group, String name, String rest) {
        return "<dependency><groupId>" + group + "</groupId><artifactId>" + name + "</artifactId><version>1</version>" + rest + "</dependency>";
    }
}
