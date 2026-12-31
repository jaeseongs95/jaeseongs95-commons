// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.build;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.artifacts.ArtifactRepositoryContainer;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.api.file.RegularFile;
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.api.artifacts.MinimalExternalModuleDependency;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.artifacts.VersionCatalogsExtension;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.attributes.Category;
import org.gradle.api.credentials.PasswordCredentials;
import org.gradle.api.file.FileCollection;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.plugins.JavaBasePlugin;
import org.gradle.api.plugins.JavaLibraryPlugin;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.publish.PublishingExtension;
import org.gradle.api.publish.VariantVersionMappingStrategy;
import org.gradle.api.publish.maven.MavenPublication;
import org.gradle.api.publish.maven.plugins.MavenPublishPlugin;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.process.CommandLineArgumentProvider;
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

    /** The JUnit tag of a test class that needs a real database. */
    static final String DATABASE_TAG = "database";

    /** The Gradle property that names the product of the database tests, and the start of the properties that name another server or driver. */
    private static final String DATABASE_PROPERTY = "commons.test.db.";

    /** A test server of ../dev/test-db/compose.yaml: the JDBC URL, the account and the file in that folder whose first line is its password. */
    private record DatabaseServer(String url, String user, String passwordFile) {
    }

    private static final Map<String, DatabaseServer> DATABASE_SERVERS = Map.of(
            "postgresql", new DatabaseServer("jdbc:postgresql://127.0.0.1:55450/commons_test", "commons_test", "test.pw"),
            "oracle", new DatabaseServer("jdbc:oracle:thin:@//127.0.0.1:55451/FREEPDB1", "commons_test", "test.pw"),
            "db2", new DatabaseServer("jdbc:db2://127.0.0.1:55452/COMMONS:currentSchema=COMMONS_TEST;", "db2inst1", "test.pw"),
            // The test server's certificate is its own, so the driver is told to trust it (the connection is on the loopback).
            "sqlserver", new DatabaseServer("jdbc:sqlserver://127.0.0.1:55453;databaseName=commons_test;trustServerCertificate=true", "commons_test", "sqlserver.pw"),
            "mariadb", new DatabaseServer("jdbc:mariadb://127.0.0.1:55454/commons_test", "commons_test", "test.pw"),
            "mysql", new DatabaseServer("jdbc:mysql://127.0.0.1:55455/commons_test", "commons_test", "test.pw"));

    /** The test database is one resource: the database tests of one module at a time. It holds nothing. */
    public abstract static class TestDatabaseUse implements BuildService<BuildServiceParameters.None> {
    }

    /** The system property of the folder or jar of the JDBC driver, told when the task runs, after the driver is downloaded. */
    private record DriverArgument(FileCollection driver) implements CommandLineArgumentProvider {
        @Classpath
        public FileCollection getDriver() {
            return driver;
        }

        @Override
        public Iterable<String> asArguments() {
            return List.of("-D" + DATABASE_PROPERTY + "driverPath=" + driver.getSingleFile().getAbsolutePath());
        }
    }

    @Override
    public void apply(Project project) {
        project.getRepositories().mavenCentral();
        ProviderFactory providers = project.getProviders();
        String veridgerUser = providers.gradleProperty("GitHubPackagesUsername")
                .orElse(providers.gradleProperty("githubUser"))
                .orElse(providers.environmentVariable("GITHUB_ACTOR"))
                .getOrNull();
        String veridgerPass = providers.gradleProperty("GitHubPackagesPassword")
                .orElse(providers.gradleProperty("githubToken"))
                .orElse(providers.environmentVariable("GITHUB_TOKEN"))
                .getOrNull();
        if (veridgerUser != null && !veridgerUser.isBlank() && veridgerPass != null && !veridgerPass.isBlank()) {
            project.getRepositories().maven(repository -> {
                repository.setName("VeridgerPackages");
                repository.setUrl("https://maven.pkg.github.com/jaeseongs95/veridger");
                repository.credentials(credentials -> {
                    credentials.setUsername(veridgerUser);
                    credentials.setPassword(veridgerPass);
                });
                repository.content(content -> content.includeGroup("org.veridger"));
            });
        }
        String veridgerLocalRepo = providers.gradleProperty("veridgerLocalRepository").getOrNull();
        if (veridgerLocalRepo != null && !veridgerLocalRepo.isBlank()) {
            Path localRepoDir = project.getRootDir().toPath().resolve(veridgerLocalRepo).normalize();
            URI localRepoUri = localRepoDir.toUri();
            project.getRepositories().maven(repository -> {
                repository.setName("VeridgerLocal");
                repository.setUrl(localRepoUri);
                repository.content(content -> content.includeGroup("org.veridger"));
            });
        }
        project.getPluginManager().apply(JavaLibraryPlugin.class);
        project.getPluginManager().apply(MavenPublishPlugin.class);
        for (String configName : List.of(
                JavaPlugin.TEST_COMPILE_CLASSPATH_CONFIGURATION_NAME,
                JavaPlugin.TEST_RUNTIME_CLASSPATH_CONFIGURATION_NAME)) {
            project.getConfigurations().named(configName).configure(config ->
                    config.getIncoming().beforeResolve(_ -> {
                        boolean hasVeridgerRepo = project.getRepositories().stream().anyMatch(repo -> {
                            if (repo instanceof MavenArtifactRepository maven) {
                                String url = maven.getUrl().toString();
                                if ("VeridgerPackages".equals(maven.getName())
                                        || "VeridgerLocal".equals(maven.getName())
                                        || url.contains("maven.pkg.github.com/jaeseongs95/veridger")) {
                                    return true;
                                }
                                boolean isCentral = ArtifactRepositoryContainer.DEFAULT_MAVEN_CENTRAL_REPO_NAME.equals(maven.getName())
                                        && url.startsWith("https://repo.maven.apache.org/maven2");
                                boolean isPluginPortal = url.startsWith("https://plugins.gradle.org/m2");
                                return !isCentral && !isPluginPortal;
                            }
                            return false;
                        });
                        if (!hasVeridgerRepo) {
                            throw new GradleException(
                                    "Cannot resolve test dependency org.veridger:ledger-test-adapter without repository access. "
                                            + "Configure GitHub Packages credentials with read:packages "
                                            + "(Gradle properties githubUser/githubToken or GitHubPackagesUsername/GitHubPackagesPassword, "
                                            + "or env vars GITHUB_ACTOR/GITHUB_TOKEN), pass -PveridgerLocalRepository=<dir>, "
                                            + "or provide a custom Maven repository via --init-script. See docs/TESTING.md for details.");
                        }
                    }));
        }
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
        project.getTasks().withType(JavaCompile.class).configureEach(compile -> {
            compile.getOptions().setEncoding("UTF-8");
            // Without "processing": with an annotation processor on the path, that category warns of every annotation the processor does not claim.
            // -parameters: Spring Data JDBC names the parameters of a @Query from the bytecode.
            compile.getOptions().getCompilerArgs().addAll(List.of("-Xlint:all,-processing", "-Werror", "-parameters"));
        });
    }

    private static void tests(Project project) {
        // A test class that needs a real database is tagged database (commons-test DatabaseTest) and runs only in databaseTest, which a run asks for when the test databases are up.
        project.getTasks().named(JavaPlugin.TEST_TASK_NAME, Test.class).configure(test -> test.useJUnitPlatform(platform -> platform.excludeTags(DATABASE_TAG)));
        databaseTest(project);
    }

    /**
     * {@code databaseTest} runs on one test server of ../dev/test-db: {@code -Pcommons.test.db.product=<name>} picks it (PostgreSQL by default) and with it the JDBC driver.
     * {@code -Pcommons.test.db.url}, {@code .user}, {@code .passwordFile} and {@code .driverPath} name another server or driver; only the path of the password file is passed on.
     */
    private static void databaseTest(Project project) {
        ProviderFactory providers = project.getProviders();
        String product = providers.gradleProperty(DATABASE_PROPERTY + "product").getOrElse("postgresql");
        DatabaseServer server = DATABASE_SERVERS.get(product);
        if (server == null) {
            throw new GradleException("-P" + DATABASE_PROPERTY + "product is one of " + new TreeSet<>(DATABASE_SERVERS.keySet()) + ", not '" + product + "'.");
        }
        VersionCatalog libs = project.getExtensions().getByType(VersionCatalogsExtension.class).named("libs");
        DependencyHandler dependencies = project.getDependencies();
        var declared = project.getConfigurations().register("jdbcDriver", configuration -> {
            configuration.setCanBeResolved(false);
            configuration.setCanBeConsumed(false);
        });
        dependencies.add(declared.getName(), dependencies.platform(library(libs, "spring-boot-bom")));
        // The driver alone: its optional companions are not needed to connect with a password.
        dependencies.addProvider(declared.getName(), library(libs, "jdbc-" + product), (ExternalModuleDependency driver) -> driver.setTransitive(false));
        var driverFiles = project.getConfigurations().register("jdbcDriverFiles", configuration -> {
            configuration.setCanBeResolved(true);
            configuration.setCanBeConsumed(false);
            configuration.extendsFrom(declared.get());
        });
        var use = project.getGradle().getSharedServices().registerIfAbsent("testDatabaseUse", TestDatabaseUse.class, service -> service.getMaxParallelUsages().set(1));
        String passwordFile = project.getRootDir().toPath().resolve("../dev/test-db").normalize().resolve(server.passwordFile()).toString();
        project.getTasks().register("databaseTest", Test.class, test -> {
            test.setDescription("Runs the tests that need a real database (tag " + DATABASE_TAG + ").");
            test.setGroup("verification");
            SourceSet tests = project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.TEST_SOURCE_SET_NAME);
            test.setTestClassesDirs(tests.getOutput().getClassesDirs());
            test.setClasspath(tests.getRuntimeClasspath());
            test.useJUnitPlatform(platform -> platform.includeTags(DATABASE_TAG));
            // The one pool of the test JVM is made by a JUnit extension of commons-test, found through META-INF/services once autodetection is on.
            test.systemProperty("junit.jupiter.extensions.autodetection.enabled", "true");
            test.systemProperty(DATABASE_PROPERTY + "url", providers.gradleProperty(DATABASE_PROPERTY + "url").getOrElse(server.url()));
            test.systemProperty(DATABASE_PROPERTY + "user", providers.gradleProperty(DATABASE_PROPERTY + "user").getOrElse(server.user()));
            test.systemProperty(DATABASE_PROPERTY + "passwordFile", providers.gradleProperty(DATABASE_PROPERTY + "passwordFile").getOrElse(passwordFile));
            String driverPath = providers.gradleProperty(DATABASE_PROPERTY + "driverPath").getOrNull();
            if (driverPath == null) {
                test.getJvmArgumentProviders().add(new DriverArgument(driverFiles.get()));
            } else {
                test.systemProperty(DATABASE_PROPERTY + "driverPath", driverPath);
            }
            test.usesService(use);
            // What the tests read is a database, not a file of this build: a run with nothing changed still has to ask it.
            test.getOutputs().upToDateWhen(_ -> false);
            test.getOutputs().doNotCacheIf("the tests read a database", _ -> true);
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
        String product = project.getProviders().gradleProperty(DATABASE_PROPERTY + "product").getOrElse("postgresql");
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
                mapping.usage("java-api", usage -> usage.fromResolutionOf("runtimeClasspath"));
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
