// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ModuleDependency;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.tasks.Sync;
import org.gradle.api.tasks.TaskProvider;

/**
 * For a module some of whose tests use a database. Those tests carry the JUnit tag
 * {@link #TAG}, and the module has two test tasks: {@code test} leaves them out, and {@code businessDbTest} runs only them. A test that must have a task of its own carries another tag
 * ({@link BusinessDbTests#separateTest}). {@link BusinessDbTests} describes the database.
 */
public abstract class BusinessDbPlugin implements Plugin<Project> {
    /** The id under which this plugin is registered. */
    static final String ID = "io.github.jaeseongs95.commons.database-tests";
    /** The JUnit tag of the tests that use the database. */
    public static final String TAG = "business-db";
    /** The JUnit tag of the test that runs the migrations on another database product; only the task {@code dbmsMigrationTest} runs it ({@link BusinessDbTests#migrationTestOnOtherProducts}). */
    static final String DBMS_TAG = "dbms-migration";

    /** Creates the plugin; instantiated by Gradle. */
    public BusinessDbPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaConventionsPlugin.class);
        TestSuites suites = project.getExtensions().getByType(TestSuites.class);
        BusinessDbTests database = project.getExtensions().create(BusinessDbTests.NAME, BusinessDbTests.class, project, drivers(project));

        suites.tasks(TestSuites.TEST).configureEach(test -> test.useJUnitPlatform(platform -> platform.excludeTags(TAG, DBMS_TAG)));
        suites.tasks(TestSuites.BUSINESS_DB_TEST).configureEach(test -> {
            test.useJUnitPlatform(platform -> platform.includeTags(TAG));
            database.runsOnTheDatabase(test);
        });
        suites.register(TestSuites.BUSINESS_DB_TEST, test -> {
            String property = "-P" + new ConsumerSettings(project.getProviders()).name("test.businessDb.");
            test.setDescription("Runs the tests tagged " + TAG + " on the database of the build's defaults, or on the one named by " + property + "url, .user and .passwordFile. "
                    + "The JDBC driver is found in " + property + "driverPath (a jar or a folder), by default the folder of the drivers this build copies.");
            test.shouldRunAfter(project.getTasks().named(TestSuites.TEST));
        });
    }

    /**
     * A product that ships no database driver is given one as a jar, and so are its tests. The database the tests run on by default has its driver here (PostgreSQL's, or the one named by
     * {@code <prefix>.test.businessDb.default.driver}), in a configuration that is on no class path (a driver on the class path would be found without the path the product is given, and hide
     * the thing under test); the task copies the jar into one folder, which is the driver path of the tests unless {@code -P<prefix>.test.businessDb.driverPath} names another jar or folder. The
     * version is that of the platforms ({@code <prefix>.java.platforms}), and only the driver itself is taken (no dependency of its). The drivers of the other products are made the same way, in a configuration of their own
     * that exists only in a run that names a product ({@link BusinessDbTests}).
     */
    private static TaskProvider<Sync> drivers(Project project) {
        DependencyHandler dependencies = project.getDependencies();
        var declared = project.getConfigurations().register("businessDbDrivers", configuration -> {
            configuration.setCanBeResolved(false);
            configuration.setCanBeConsumed(false);
        });
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        for (String bom : settings.list("java.platforms", List.of("spring-boot-bom"))) {
            dependencies.add(declared.getName(), dependencies.platform(JavaConventionsPlugin.library(JavaConventionsPlugin.catalog(project), bom)));
        }
        ModuleDependency driver = project.getDependencyFactory().create(settings.property("test.businessDb.default.driver").getOrElse("org.postgresql:postgresql"));
        driver.setTransitive(false);
        dependencies.add(declared.getName(), driver);
        var files = project.getConfigurations().register("businessDbDriverFiles", configuration -> {
            configuration.setCanBeResolved(true);
            configuration.setCanBeConsumed(false);
            configuration.extendsFrom(declared.get());
        });
        return project.getTasks().register("copyBusinessDbDrivers", Sync.class, copy -> {
            copy.setDescription("Copies the JDBC driver of the database the business-db tests run on into one folder, the driver path of those tests.");
            copy.from(files);
            copy.into(BusinessDbTests.driverFolder(project));
        });
    }
}
