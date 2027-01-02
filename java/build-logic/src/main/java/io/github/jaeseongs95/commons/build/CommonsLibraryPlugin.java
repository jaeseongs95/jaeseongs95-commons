// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import java.io.File;
import java.util.List;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.gradle.DatabaseTestsPlugin;
import io.github.jaeseongs95.commons.gradle.RandomTestOrder;
import io.github.jaeseongs95.commons.gradle.TestIsolationPlugin;
import org.gradle.api.Action;
import org.gradle.api.file.RegularFile;
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.MinimalExternalModuleDependency;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.artifacts.VersionCatalogsExtension;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.attributes.Category;
import org.gradle.api.credentials.PasswordCredentials;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.plugins.JavaBasePlugin;
import org.gradle.api.plugins.JavaLibraryPlugin;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.publish.PublishingExtension;
import org.gradle.api.publish.VariantVersionMappingStrategy;
import org.gradle.api.publish.maven.MavenPublication;
import org.gradle.api.publish.maven.plugins.MavenPublishPlugin;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.testing.jacoco.plugins.JacocoPlugin;
import org.gradle.testing.jacoco.plugins.JacocoPluginExtension;
import org.gradle.testing.jacoco.tasks.JacocoReport;

/**
 * The conventions of every shared module: a Java 25 library compiled without warnings, tested on the JUnit Platform, and published as one Maven
 * artifact {@code io.github.jaeseongs95.commons:<module>} with its sources, its Javadoc and a POM whose versions are resolved, so a consumer needs no BOM to read it.
 */
public final class CommonsLibraryPlugin implements Plugin<Project> {

    /** The Maven registry of GitHub Packages that holds the modules: <a href="https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-apache-maven-registry">https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-apache-maven-registry</a> */
    static final String PUBLISH_URL = "https://maven.pkg.github.com/jaeseongs95/jaeseongs95-commons";

    /**
     * The name of the repository and of its credentials: Gradle reads them from the properties GitHubPackagesUsername and GitHubPackagesPassword (the release workflow sets them
     * from its GITHUB_TOKEN; on a machine, a token with write:packages in the Gradle user home). <a href="https://docs.gradle.org/current/userguide/publishing_maven.html">https://docs.gradle.org/current/userguide/publishing_maven.html</a>
     */
    static final String PUBLISH_CREDENTIALS = "GitHubPackages";

    /** The name of the file repository of the end-to-end tests. */
    static final String E2E_REPOSITORY = "E2e";

    /** The name of the local staging repository used by the release workflow before uploading verified artifacts. */
    static final String STAGING_REPOSITORY = "Staging";

    /** The attribute and values of what {@link #offerCoverage} offers; the root build script asks for them by the same names. */
    static final Attribute<String> COVERAGE_KIND = Attribute.of("io.github.jaeseongs95.commons.coverage", String.class);
    static final String COVERAGE_CATEGORY = "commons-coverage";
    static final String COVERAGE_DATA = "commons-coverage-data";
    static final String COVERAGE_CLASSES = "commons-coverage-classes";
    static final String COVERAGE_SOURCES = "commons-coverage-sources";

    /** The property with further compiler arguments, separated by spaces (the name the java-conventions plugin uses). */
    private static final String COMPILER_ARGS_PROPERTY = "commons.java.compilerArgs";

    /** The property of the database-tests plugin that names another database product than the default. */
    private static final String DBMS_PROPERTY = "commons.test.dbms";

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaLibraryPlugin.class);
        project.getPluginManager().apply(MavenPublishPlugin.class);
        project.getPluginManager().apply(VeridgerTestRepositoryPlugin.class);
        java(project);
        dependencies(project);
        compilation(project);
        tests(project);
        coverage(project);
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
        dependencies.add(JavaPlugin.TEST_IMPLEMENTATION_CONFIGURATION_NAME, library(libs, "veridger-test-adapter"));
        dependencies.add(JavaPlugin.TEST_RUNTIME_ONLY_CONFIGURATION_NAME, "org.junit.platform:junit-platform-launcher");
    }

    private static Provider<MinimalExternalModuleDependency> library(VersionCatalog libs, String alias) {
        return libs.findLibrary(alias).orElseThrow(() -> new IllegalStateException("gradle/libs.versions.toml has no library " + alias));
    }

    private static void compilation(Project project) {
        List<String> added = project.getProviders().gradleProperty(COMPILER_ARGS_PROPERTY)
                .map(value -> Stream.of(value.split("\\s+")).filter(word -> !word.isEmpty()).toList())
                .getOrElse(List.of());
        File lombokConfig = new File(project.getRootDir(), "lombok.config");
        project.getTasks().withType(JavaCompile.class).configureEach(compile -> {
            compile.getOptions().setEncoding("UTF-8");
            // Lombok reads this file by itself, so Gradle is told that the classes depend on it.
            compile.getInputs().files(lombokConfig).withPropertyName("lombokConfig").withPathSensitivity(PathSensitivity.NONE);
            compile.getOptions().getRelease().set(25);
            // Without "processing": with an annotation processor on the path, that category warns of every annotation the processor does not claim.
            // -parameters: Spring Data JDBC names the parameters of a @Query from the bytecode.
            compile.getOptions().getCompilerArgs().addAll(List.of("-Xlint:all,-processing", "-Werror", "-parameters"));
            // A short-lived program must start fast: its classes make no invokedynamic call site when they first join strings.
            compile.getOptions().getCompilerArgs().add("-XDstringConcat=inline");
            compile.getOptions().getCompilerArgs().addAll(added);
        });
    }

    /**
     * A test class that needs a real database is tagged database (commons-test-database DatabaseTest) and runs only in {@code databaseTest}, which the database-tests plugin of commons-gradle
     * registers and a run asks for when the test databases are up. gradle.properties states the servers of ../dev/test-db.
     */
    private static void tests(Project project) {
        project.getPluginManager().apply(DatabaseTestsPlugin.class);
        // Every test task runs apart from the machine and the session, without the tokens of the pipeline, and is never replayed from the build cache.
        project.getPluginManager().apply(TestIsolationPlugin.class);
        project.getTasks().withType(Test.class).configureEach(test -> {
            // A test tagged browser needs a browser on the machine; a run that has one asks for it with -Pcommons.test.browser.
            boolean browsers = project.getProviders().gradleProperty("commons.test.browser").isPresent();
            test.useJUnitPlatform(platform -> platform.excludeTags(browsers ? new String[0] : new String[] {"browser"}));
            RandomTestOrder.apply(project, test);
            // One zone and one encoding on every machine, so that a test does not pass by where it ran.
            test.jvmArgs("-Duser.timezone=UTC", "-Dfile.encoding=UTF-8");
            test.testLogging(logging -> {
                logging.events("failed");
                logging.setExceptionFormat(TestExceptionFormat.FULL);
            });
        });
    }

    /** Line and branch coverage of the tests of the module, as XML and HTML. No minimum is enforced: the numbers are read, not gated. */
    private static void coverage(Project project) {
        project.getPluginManager().apply(JacocoPlugin.class);
        VersionCatalog libs = project.getExtensions().getByType(VersionCatalogsExtension.class).named("libs");
        project.getExtensions().getByType(JacocoPluginExtension.class)
                .setToolVersion(libs.findVersion("jacoco").orElseThrow(() -> new IllegalStateException("gradle/libs.versions.toml has no version jacoco")).getRequiredVersion());
        TaskProvider<JacocoReport> report = project.getTasks().named("jacocoTestReport", JacocoReport.class, task -> {
            task.dependsOn(project.getTasks().named(JavaPlugin.TEST_TASK_NAME));
            // databaseTest is not run for a report; when it ran, its data counts too.
            task.mustRunAfter("databaseTest");
            task.getExecutionData().setFrom(project.getLayout().getBuildDirectory().dir("jacoco").map(folder -> folder.getAsFileTree().matching(files -> files.include("*.exec"))));
            task.getReports().getXml().getRequired().set(true);
            task.getReports().getHtml().getRequired().set(true);
        });
        // One coverage file per product, so that the runs on the six servers add up in the reports instead of the last one replacing the others. Set here, after the JaCoCo plugin:
        // the action given to register runs before the plugin's configureEach has added the extension to the task.
        String product = project.getProviders().gradleProperty(DBMS_PROPERTY).getOrElse("postgresql");
        project.getTasks().named("databaseTest", Test.class).configure(test -> test.getExtensions().getByType(JacocoTaskExtension.class)
                .setDestinationFile(project.getLayout().getBuildDirectory().file("jacoco/databaseTest-" + product + ".exec").map(RegularFile::getAsFile)));
        project.getTasks().named(JavaBasePlugin.CHECK_TASK_NAME, check -> check.dependsOn(report));
        offerCoverage(project);
    }

    /**
     * What the root project's report of all modules takes of this one: the folder of its execution data files (of every test task, and of the builds its tests start), the folder of its
     * compiled main classes and its source folders. Another project reads them through these configurations and never reaches into this project
     * (<a href="https://docs.gradle.org/current/userguide/how_to_share_outputs_between_projects.html">Gradle, sharing outputs between projects</a>). Asking for the data runs {@code test}.
     */
    private static void offerCoverage(Project project) {
        SourceSet main = project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        offer(project, "coverageDataElements", COVERAGE_DATA, outgoing -> outgoing.getOutgoing().artifact(project.getLayout().getBuildDirectory().dir("jacoco"),
                artifact -> artifact.builtBy(project.getTasks().named(JavaPlugin.TEST_TASK_NAME))));
        offer(project, "coverageClassesElements", COVERAGE_CLASSES, outgoing -> outgoing.getOutgoing().artifact(
                project.getTasks().named(main.getCompileJavaTaskName(), JavaCompile.class).flatMap(JavaCompile::getDestinationDirectory)));
        offer(project, "coverageSourcesElements", COVERAGE_SOURCES, outgoing -> main.getJava().getSrcDirs().forEach(folder -> outgoing.getOutgoing().artifact(folder)));
    }

    private static void offer(Project project, String name, String kind, Action<? super Configuration> artifacts) {
        project.getConfigurations().register(name, configuration -> {
            configuration.setCanBeResolved(false);
            configuration.setCanBeConsumed(true);
            ObjectFactory objects = project.getObjects();
            configuration.attributes(attributes -> attributes
                    .attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, COVERAGE_CATEGORY))
                    .attribute(COVERAGE_KIND, kind));
            artifacts.execute(configuration);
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
                // The compile class path: it also holds the compileOnlyApi dependencies, which would otherwise be published without a version.
                mapping.usage("java-api", usage -> usage.fromResolutionOf("compileClasspath"));
                mapping.usage("java-runtime", VariantVersionMappingStrategy::fromResolutionResult);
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
        // A folder of this build that the end-to-end tests consume the artifacts from (publishAllPublicationsToE2eRepository).
        publishing.getRepositories().maven(repository -> {
            repository.setName(E2E_REPOSITORY);
            repository.setUrl(project.getLayout().getSettingsDirectory().dir("build/e2e-repository"));
        });
        // A folder of this build where the release workflow stages verified publications before uploading them (publishAllPublicationsToStagingRepository).
        publishing.getRepositories().maven(repository -> {
            repository.setName(STAGING_REPOSITORY);
            repository.setUrl(project.getLayout().getSettingsDirectory().dir("build/staging-repository"));
        });
    }
}
