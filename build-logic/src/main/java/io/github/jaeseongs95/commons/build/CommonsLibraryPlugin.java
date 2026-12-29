// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import java.util.List;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.MinimalExternalModuleDependency;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.artifacts.VersionCatalogsExtension;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.credentials.PasswordCredentials;
import org.gradle.api.plugins.JavaLibraryPlugin;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.publish.PublishingExtension;
import org.gradle.api.publish.maven.MavenPublication;
import org.gradle.api.publish.maven.plugins.MavenPublishPlugin;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.jvm.toolchain.JavaLanguageVersion;

/**
 * The conventions of every shared module: a Java 25 library compiled without warnings, tested on the JUnit Platform, and published as one Maven
 * artifact {@code io.github.jaeseongs95.commons:<module>} with its sources, its Javadoc and a POM whose versions are resolved, so a consumer needs no BOM to read it.
 */
public final class CommonsLibraryPlugin implements Plugin<Project> {

    /** The Maven registry of GitHub Packages that holds the modules: https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-apache-maven-registry */
    static final String PUBLISH_URL = "https://maven.pkg.github.com/jaeseongs95/jaeseongs95-commons";

    /**
     * The name of the repository and of its credentials: Gradle reads them from the properties GitHubPackagesUsername and GitHubPackagesPassword (the release workflow sets them
     * from its GITHUB_TOKEN; on a machine, a token with write:packages in the Gradle user home). https://docs.gradle.org/current/userguide/publishing_maven.html
     */
    static final String PUBLISH_CREDENTIALS = "GitHubPackages";

    /** The JUnit tag of a test class that needs a real database. */
    static final String DATABASE_TAG = "business-db";

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaLibraryPlugin.class);
        project.getPluginManager().apply(MavenPublishPlugin.class);
        java(project);
        dependencies(project);
        compilation(project);
        tests(project);
        publishing(project);
    }

    private static void java(Project project) {
        JavaPluginExtension java = project.getExtensions().getByType(JavaPluginExtension.class);
        java.getToolchain().getLanguageVersion().set(JavaLanguageVersion.of(25));
        java.withSourcesJar();
        java.withJavadocJar();
    }

    private static void dependencies(Project project) {
        VersionCatalog libs = project.getExtensions().getByType(VersionCatalogsExtension.class).named("libs");
        DependencyHandler dependencies = project.getDependencies();
        Provider<MinimalExternalModuleDependency> bom = library(libs, "spring-boot-bom");
        // The Spring Boot BOM picks the versions of what a module uses, the Jackson BOM lifts Jackson above Boot's line; the published POM carries the resolved versions (versionMapping below).
        for (String configuration : List.of(JavaPlugin.IMPLEMENTATION_CONFIGURATION_NAME, JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME,
                JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME, JavaPlugin.TEST_COMPILE_ONLY_CONFIGURATION_NAME,
                JavaPlugin.TEST_ANNOTATION_PROCESSOR_CONFIGURATION_NAME, JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME)) {
            dependencies.add(configuration, dependencies.platform(bom));
            dependencies.add(configuration, dependencies.platform(library(libs, "jackson-bom")));
        }
        // The nullness annotations are part of the API (Spring's own API uses JSpecify), so a consumer's IDE and checker see them.
        dependencies.add(JavaPlugin.API_CONFIGURATION_NAME, "org.jspecify:jspecify");
        // @Untainted marks a parameter that takes SQL text of the program, never of a user; it is read when compiling only.
        dependencies.add(JavaPlugin.COMPILE_ONLY_API_CONFIGURATION_NAME, library(libs, "checker-qual"));
        dependencies.add(JavaPlugin.TEST_COMPILE_ONLY_CONFIGURATION_NAME, library(libs, "checker-qual"));
        // Lombok writes code while compiling; nothing of it is needed at run time, so no module ships it.
        for (String[] pair : List.of(new String[] {JavaPlugin.COMPILE_ONLY_CONFIGURATION_NAME, JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME},
                new String[] {JavaPlugin.TEST_COMPILE_ONLY_CONFIGURATION_NAME, JavaPlugin.TEST_ANNOTATION_PROCESSOR_CONFIGURATION_NAME})) {
            dependencies.add(pair[0], "org.projectlombok:lombok");
            dependencies.add(pair[1], "org.projectlombok:lombok");
        }
        dependencies.add(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME, "org.junit.jupiter:junit-jupiter");
        dependencies.add(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME, "org.assertj:assertj-core");
        dependencies.add(JavaPlugin.TEST_RUNTIME_ONLY_CONFIGURATION_NAME, "org.junit.platform:junit-platform-launcher");
    }

    private static Provider<MinimalExternalModuleDependency> library(VersionCatalog libs, String alias) {
        return libs.findLibrary(alias).orElseThrow(() -> new IllegalStateException("gradle/libs.versions.toml has no library " + alias));
    }

    private static void compilation(Project project) {
        project.getTasks().withType(JavaCompile.class).configureEach(compile -> {
            compile.getOptions().setEncoding("UTF-8");
            // Without "processing": with an annotation processor on the path, that category warns of every annotation the processor does not claim.
            // -parameters: Spring Data JDBC names the parameters of a @Query from the bytecode.
            compile.getOptions().getCompilerArgs().addAll(List.of("-Xlint:all,-processing", "-Werror", "-parameters"));
        });
    }

    private static void tests(Project project) {
        // A test class that needs a real database is tagged business-db (commons-test DatabaseTest) and runs only in databaseTest, which a run asks for when the test databases are up.
        project.getTasks().named(JavaPlugin.TEST_TASK_NAME, Test.class).configure(test -> test.useJUnitPlatform(platform -> platform.excludeTags(DATABASE_TAG)));
        project.getTasks().register("databaseTest", Test.class, test -> {
            test.setDescription("Runs the tests that need a real database (tag " + DATABASE_TAG + ").");
            test.setGroup("verification");
            SourceSet tests = project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.TEST_SOURCE_SET_NAME);
            test.setTestClassesDirs(tests.getOutput().getClassesDirs());
            test.setClasspath(tests.getRuntimeClasspath());
            test.useJUnitPlatform(platform -> platform.includeTags(DATABASE_TAG));
        });
    }

    private static void publishing(Project project) {
        PublishingExtension publishing = project.getExtensions().getByType(PublishingExtension.class);
        // A Gradle plugin module (java-gradle-plugin, applied before this plugin) gets its publications from that plugin: the jar and one marker per plugin id.
        if (!project.getPluginManager().hasPlugin("java-gradle-plugin")) {
            publishing.getPublications().register("maven", MavenPublication.class, publication -> publication.from(project.getComponents().getByName("java")));
        }
        publishing.getPublications().withType(MavenPublication.class).configureEach(publication -> {
            // Write the resolved versions into the POM, so a consumer without the Spring Boot BOM still gets exact versions.
            publication.versionMapping(mapping -> {
                mapping.usage("java-api", usage -> usage.fromResolutionOf("runtimeClasspath"));
                mapping.usage("java-runtime", usage -> usage.fromResolutionResult());
            });
            publication.pom(pom -> {
                pom.getName().set(project.getName());
                pom.getDescription().set(project.provider(() -> project.getDescription() == null ? project.getName() : project.getDescription()));
                pom.getUrl().set("https://github.com/jaeseongs95/jaeseongs95-commons");
                pom.licenses(licenses -> licenses.license(license -> {
                    license.getName().set("Apache License, Version 2.0");
                    license.getUrl().set("https://www.apache.org/licenses/LICENSE-2.0.txt");
                }));
                pom.scm(scm -> {
                    scm.getUrl().set("https://github.com/jaeseongs95/jaeseongs95-commons");
                    scm.getConnection().set("scm:git:https://github.com/jaeseongs95/jaeseongs95-commons.git");
                });
            });
        });
        // The credentials are asked for only by a publishing task, so a build that publishes nothing needs none.
        publishing.getRepositories().maven(repository -> {
            repository.setName(PUBLISH_CREDENTIALS);
            repository.setUrl(PUBLISH_URL);
            repository.credentials(PasswordCredentials.class);
        });
    }
}
