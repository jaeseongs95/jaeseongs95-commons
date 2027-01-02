// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.file.Directory;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.Sync;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.testing.Test;
import org.jspecify.annotations.Nullable;

/**
 * The extension {@code databaseTests} of a module whose tests use a database: which lane each of its tasks runs on, and what a task that runs on the database needs. {@code <prefix>} below is
 * the Gradle property {@code commons.propertyPrefix} of the consuming build, by default {@code commons}. A suite of the module runs on the database when the script says so
 * ({@link #runsOnTheDatabase(String...)}); {@code databaseTest} always does.
 *
 * <p>The database is the one the build states as its default (typically in gradle.properties), unless the run names another one: {@code -P<prefix>.test.database.url=<jdbc url>},
 * {@code .user=<account>} and {@code .passwordFile=<file whose first line is the password>}. A run that names any of these settings names its databases itself, and a task whose connection is
 * then not stated fails before it starts. A database that does not answer fails the tests, never skips them. The default is stated by:
 * <ul>
 * <li>{@code <prefix>.test.database.default.url}: the JDBC URL, in which {@code {account}} stands for the account of the lane;</li>
 * <li>{@code .default.user}: the account of lane 1;</li>
 * <li>{@code .default.laneUser}: the account of lane n from 2, in which {@code {user}} and {@code {lane}} stand for the account of lane 1 and the number; by default {@code {user}_l{lane}};</li>
 * <li>{@code .default.passwordFile}: the file with the password of every lane, relative to the root folder of the build;</li>
 * <li>{@code .default.driver}: the JDBC driver, a module ({@code group:name}) or an alias of the version catalog, by default {@code org.postgresql:postgresql};</li>
 * <li>{@code .default.applicationUser} and {@code .default.applicationPasswordFile}: the second, less privileged account, for a build that has one; {@code {lane}} stands for the number.</li>
 * </ul>
 * Without a stated default, a run must name its database.
 *
 * <p>{@code -P<prefix>.test.database.connections=<number>} limits the connections that the leased databases of one test JVM hold together; it reaches every database task as the system
 * property of that name, and names no database.
 *
 * <p>A run that names a database passes {@code .applicationUser} and {@code .applicationPasswordFile} only when it names them too. A relative password file or driver path is read from the root folder of
 * the build.
 *
 * <p>Unless the build says otherwise, the database is one resource whose schemas the test classes drop and migrate anew, so the work that uses it is one at a time: a build service allows one
 * user, and a task holds it for its whole run, in one JVM, one test class after the other ({@link #getMaxParallelForks()}). The database tasks of a build run at the same time on several databases, the lanes. Lane 1 is the database of
 * {@code -P<prefix>.test.database.*}; lane n (from 2) is the one of {@code -P<prefix>.test.database.lane<n>.url}, {@code .user} and {@code .passwordFile}, a database of its own (and an
 * account of its own, so that each may size its connection pool for one account's limit). A lane that is not stated is lane 1, so a run that names one database runs every task on it, one at
 * a time.
 *
 * <p>The test JVMs of a database task at the same time are {@code -P<prefix>.test.forks}, else what its suite states ({@link TestSuites.Suite#getForks()}), else {@link #getMaxParallelForks()}.
 *
 * <p>{@code -P<prefix>.test.dbms=<product>} runs those same tasks on the test server of another product instead: its driver, address, account and password file, one database and so one lane.
 * The products are those of {@code <prefix>.test.dbms.products} (comma separated), each with {@code <prefix>.test.dbms.product.<name>.driver}, {@code .url}, {@code .user} and
 * {@code .passwordFile}. {@code -P<prefix>.test.dbms.url}, {@code .user}, {@code .passwordFile} and {@code .driverPath} name another server or driver. The
 * {@code <prefix>.test.database.*} settings then name only the database {@code dbmsMigrationTest} compares with.
 */
public abstract class DatabaseTestsExtension {
    /** The name of the extension. */
    static final String NAME = "databaseTests";
    private static final List<String> SETTINGS = List.of("url", "user", "passwordFile");
    /** The settings of the second, less privileged account of a database, which a build need not state. */
    private static final List<String> APPLICATION_SETTINGS = List.of("applicationUser", "applicationPasswordFile");
    private static final String DBMS_TASK = "dbmsMigrationTest";

    /** A test server of another product: the driver module, the address, the account and the file with its password. */
    private record Product(String driver, String url, String user, String passwordFile) {
    }

    /** The database of one lane; it holds nothing. */
    public abstract static class SharedDatabase implements BuildService<BuildServiceParameters.None> {
        /** Creates the build service; instantiated by Gradle. */
        public SharedDatabase() {
        }
    }

    private final Project project;
    private final TaskProvider<Sync> drivers;
    private final Set<String> databaseSuites = new HashSet<>();
    /** The database tasks of one lane that run at the same time. */
    private final int maxParallelTasks;
    private final ConsumerSettings settings;
    /** The start of the names of the connection settings, {@code <prefix>.test.database.} */
    private final String property;
    /** The property that names the other database product the database tasks and {@code dbmsMigrationTest} run on; without it there is no {@code dbmsMigrationTest}. */
    private final String dbmsProperty;
    /** A property that names a database: a connection setting of lane 1 or of any lane n. */
    private final Pattern namesADatabase;
    /** The other product the run names, or null: the database of the build's defaults or of its settings. */
    private final @Nullable OtherProduct other;

    /**
     * Creates the extension for a module whose tests use a database; instantiated by Gradle.
     *
     * @param project the Gradle project to which this extension belongs
     * @param drivers the task that copies the default JDBC driver into the driver folder
     */
    @Inject
    public DatabaseTestsExtension(Project project, TaskProvider<Sync> drivers) {
        this.project = project;
        this.drivers = drivers;
        this.settings = new ConsumerSettings(project.getProviders());
        this.property = settings.name("test.database.");
        this.dbmsProperty = settings.name("test.dbms");
        this.namesADatabase = Pattern.compile(Pattern.quote(property) + "(lane\\d+\\.)?(url|user|passwordFile|applicationUser|applicationPasswordFile)");
        this.maxParallelTasks = settings.positiveInt("test.database.maxParallelTasks", 1);
        // Made here, while the plugin is applied: a configuration or a task cannot be registered while another task is being configured.
        this.other = otherProduct();
    }

    /** The product a run names: its name, the settings of its test server ({@code url}, {@code user}, {@code passwordFile}, {@code driverPath}) and the task that copies its driver. */
    private record OtherProduct(String name, Map<String, String> settings, TaskProvider<Sync> drivers) {
    }

    private @Nullable OtherProduct otherProduct() {
        ProviderFactory providers = project.getProviders();
        String name = providers.gradleProperty(dbmsProperty).getOrNull();
        if (name == null) {
            return null;
        }
        List<String> products = settings.list("test.dbms.products", List.of()).stream().sorted().toList();
        if (!products.contains(name)) {
            throw new GradleException("-P" + dbmsProperty + " is one of " + products + " (" + dbmsProperty + ".products), not '" + name + "'.");
        }
        Product product = new Product(productSetting(name, "driver"), productSetting(name, "url"), productSetting(name, "user"), productSetting(name, "passwordFile"));
        Map<String, String> server = new LinkedHashMap<>();
        server.put("url", product.url());
        server.put("user", product.user());
        server.put("passwordFile", inRoot(product.passwordFile()));
        server.put("driverPath", project.getLayout().getBuildDirectory().dir("dbms-drivers").get().getAsFile().getAbsolutePath());
        for (String setting : APPLICATION_SETTINGS) {
            String value = providers.gradleProperty(dbmsProperty + ".product." + name + "." + setting).getOrNull();
            if (value != null) {
                server.put(setting, fromRoot(setting, value));
            }
        }
        for (String setting : Stream.concat(Stream.of("url", "user", "passwordFile", "driverPath"), APPLICATION_SETTINGS.stream()).toList()) {
            String value = providers.gradleProperty(dbmsProperty + "." + setting).getOrNull();
            if (value != null) {
                server.put(setting, fromRoot(setting, value));
            }
        }
        return new OtherProduct(name, server, otherDrivers(product));
    }

    private String productSetting(String product, String setting) {
        String name = dbmsProperty + ".product." + product + "." + setting;
        String value = project.getProviders().gradleProperty(name).getOrNull();
        if (value == null) {
            throw new GradleException("The database product " + product + " needs the property " + name + ".");
        }
        return value;
    }

    private String inRoot(String path) {
        return project.getRootDir().toPath().resolve(path).normalize().toFile().getAbsolutePath();
    }

    /** The value of a setting; one that names a file or a folder ({@code passwordFile}, {@code driverPath}) is read from the root folder of the build. */
    private String fromRoot(String setting, String value) {
        return setting.endsWith("File") || setting.endsWith("Path") ? inRoot(value) : value;
    }

    /** The driver path of the default database: the one the run names, else the folder of the drivers this build copies. */
    private String defaultDriverPath() {
        return project.getProviders().gradleProperty(property + "driverPath").map(this::inRoot)
                .getOrElse(driverFolder(project).get().getAsFile().getAbsolutePath());
    }

    /** The folder the drivers are copied into, the driver path of the tests. */
    static Provider<Directory> driverFolder(Project project) {
        return project.getLayout().getBuildDirectory().dir("database-drivers");
    }

    /**
     * The lane of each task that is not on lane 1, by its name. A part or a split of a suite that is not named takes the lane of its suite. A PIT run takes the lane of {@code databaseTest}.
     *
     * @return map property from task name to 1-based lane number
     */
    public abstract MapProperty<String, Integer> getLanes();

    /**
     * The test JVMs of a database task at the same time, by default {@code <prefix>.test.database.maxParallelForks}, else 1. More than one is for tests that give each JVM a database of its
     * own; how many database tasks of one lane run at the same time is {@code <prefix>.test.database.maxParallelTasks} (1), one number for the whole build.
     *
     * @return property holding the number of forks
     */
    public abstract Property<Integer> getMaxParallelForks();

    /**
     * States suites of the module that use the database: each task of them, its parts and splits included, is given its lane, the driver, the connection and the pool, and runs one test class at
     * a time.
     *
     * @param names names of suites the module has ({@link TestSuites#suite})
     * @throws GradleException if a name is no suite of the module
     */
    public void runsOnTheDatabase(String... names) {
        TestSuites suites = project.getExtensions().getByType(TestSuites.class);
        for (String name : names) {
            if (!suites.isSuite(name)) {
                throw new GradleException("databaseTests.runsOnTheDatabase: there is no suite " + name + "; declare it first with testSuites.suite");
            }
            if (databaseSuites.add(name)) {
                suites.tasks(name).configureEach(this::runsOnTheDatabase);
                if (other != null) {
                    suites.withoutSplits(name);
                }
            }
        }
    }

    /** Gives a Test task the database. */
    void runsOnTheDatabase(Test test) {
        Lane lane = laneOf(test.getName());
        hold(test, lane);
        if (other == null) {
            test.systemProperty(property + "driverPath", defaultDriverPath());
        } else {
            // The lane's connection below is the other product's; this is its driver.
            test.systemProperty(property + "driverPath", other.settings().get("driverPath"));
        }
        int forks = getMaxParallelForks().get();
        if (forks < 1) {
            throw new GradleException("databaseTests.maxParallelForks must be at least 1, not " + forks);
        }
        project.getExtensions().getByType(TestSuites.class).forks(test, forks);
        neverReplayed(test);
        limitConnections(test);
        lane.connection().forEach((setting, value) -> test.systemProperty(property + setting, value));
    }

    private void limitConnections(Test test) {
        String connections = project.getProviders().gradleProperty(property + "connections").getOrNull();
        if (connections != null) {
            test.systemProperty(property + "connections", connections);
        }
    }

    /** What the tests read is a database, not a file of this build: a run with nothing changed still has to ask it, and no cache holds its answer. */
    private static void neverReplayed(Test test) {
        test.getOutputs().upToDateWhen(_ -> false);
        test.getOutputs().doNotCacheIf("the state of the test database is an input that Gradle cannot see", _ -> true);
    }

    /**
     * Registers {@code dbmsMigrationTest} when the run names a product ({@code -P<prefix>.test.dbms=<product>}); otherwise the module has no such task. It
     * runs the tests tagged {@link DatabaseTestsPlugin#DBMS_TAG}: the migrations on that product's test server, compared with the database of {@code databaseTest}.
     * {@code -P<prefix>.test.dbms.url}, {@code .user}, {@code .passwordFile} and {@code .driverPath} name another server or driver; only paths of password files are passed on.
     */
    public void migrationTestOnOtherProducts() {
        if (other == null) {
            return;
        }
        String name = other.name();
        project.getExtensions().getByType(TestSuites.class).register(DBMS_TASK, SourceSet.TEST_SOURCE_SET_NAME, test -> {
            test.setDescription("Runs the migrations on the test server of " + name + " and compares the schema with that of the database of databaseTest.");
            test.useJUnitPlatform(platform -> platform.includeTags(DatabaseTestsPlugin.DBMS_TAG));
            test.getInputs().files(other.drivers()).withPropertyName("dbmsDrivers");
            // The other side of the comparison is the database of lane 1, which this task then holds as databaseTest does.
            Lane lane = lane(1);
            hold(test, lane);
            lane.connection().forEach((setting, value) -> test.systemProperty(property + setting, value));
            test.systemProperty(property + "driverPath", defaultDriverPath());
            limitConnections(test);
            test.systemProperty(dbmsProperty, name);
            other.settings().forEach((setting, value) -> test.systemProperty(dbmsProperty + "." + setting, value));
            test.setMaxParallelForks(1);
            neverReplayed(test);
        });
    }

    /** The product's driver alone, at the version of the platforms, in one folder: on no class path, as the default database's driver is ({@link DatabaseTestsPlugin}). */
    private TaskProvider<Sync> otherDrivers(Product product) {
        DependencyHandler dependencies = project.getDependencies();
        var declared = project.getConfigurations().register("dbmsDrivers", configuration -> {
            configuration.setCanBeResolved(false);
            configuration.setCanBeConsumed(false);
        });
        for (String bom : settings.list("java.platforms", List.of("spring-boot-bom"))) {
            dependencies.add(declared.getName(), dependencies.platform(JavaConventionsPlugin.library(JavaConventionsPlugin.catalog(project), bom)));
        }
        DatabaseTestsPlugin.addDriver(project, declared.getName(), product.driver());
        var files = project.getConfigurations().register("dbmsDriverFiles", configuration -> {
            configuration.setCanBeResolved(true);
            configuration.setCanBeConsumed(false);
            configuration.extendsFrom(declared.get());
        });
        return project.getTasks().register("copyDbmsDrivers", Sync.class, copy -> {
            copy.setDescription("Copies the JDBC driver of the database product the run names into one folder.");
            copy.from(files);
            copy.into(project.getLayout().getBuildDirectory().dir("dbms-drivers"));
        });
    }

    /** Lets a task that starts the tests itself hold the database of {@code databaseTest}; the connection reaches its JVMs with the other system properties of that suite. */
    void holdForSuite(Task task) {
        hold(task, laneOf(TestSuites.DATABASE_TEST));
    }

    private void hold(Task task, Lane lane) {
        task.usesService(project.getGradle().getSharedServices().registerIfAbsent(lane.number() == 1 ? "sharedDatabase" : "sharedDatabaseLane" + lane.number(), SharedDatabase.class,
                service -> service.getMaxParallelUsages().set(maxParallelTasks)));
        task.getInputs().files(drivers).withPropertyName("databaseDrivers");
        // dbmsMigrationTest states this input itself (its lane is the default database's).
        if (other != null && !task.getName().equals(DBMS_TASK)) {
            task.getInputs().files(other.drivers()).withPropertyName("otherProductDrivers");
        }
        // The first action: a request for these tests without the connection is a failure, never a run that skips them.
        task.doFirst("requireDatabase", new RequireConnection(property, lane.missing()));
    }

    /** One lane: its number and the settings of its connection that are stated. */
    private record Lane(int number, Map<String, String> connection, String property) {
        List<String> missing() {
            String lanePrefix = number == 1 ? property : property + "lane" + number + ".";
            return SETTINGS.stream().filter(setting -> !connection.containsKey(setting)).map(setting -> "-P" + lanePrefix + setting).toList();
        }
    }

    /**
     * The task's lane: its own when that lane's database is stated (in full, or partially so missing settings fail closed), falling back to lane 1 only when no setting of the lane is
     * given. A part or a split of a suite ({@code databaseTestPart1}) inherits its suite's lane unless it states its own. A run that names another product has that one database, lane 1.
     */
    private Lane laneOf(String taskName) {
        if (other != null) {
            Map<String, String> connection = new LinkedHashMap<>(other.settings());
            connection.remove("driverPath");
            return new Lane(1, connection, property);
        }
        Map<String, Integer> lanes = getLanes().get();
        Integer configured = lanes.get(taskName);
        if (configured == null) {
            configured = lanes.get(project.getExtensions().getByType(TestSuites.class).owningSuite(taskName));
        }
        int laneNumber = configured != null ? configured : 1;
        if (laneNumber < 1) {
            throw new GradleException("The lane of " + taskName + " must be at least 1, not " + laneNumber);
        }
        Lane wanted = lane(laneNumber);
        if (laneNumber > 1 && wanted.connection().isEmpty()) {
            return lane(1);
        }
        if (laneNumber > 1 && !wanted.missing().isEmpty()) {
            throw new GradleException(taskName + " needs a database and lane " + laneNumber + " is incomplete: missing " + String.join(", ", wanted.missing())
                    + ". Give -P" + property + "lane" + laneNumber + ".url=<jdbc url> -P" + property + "lane" + laneNumber + ".user=<account> -P" + property + "lane" + laneNumber
                    + ".passwordFile=<file>");
        }
        return wanted;
    }

    private Lane lane(int number) {
        boolean named = project.getProviders().gradlePropertiesPrefixedBy(property).get().keySet().stream().anyMatch(name -> namesADatabase.matcher(name).matches());
        if (!named) {
            return new Lane(number, defaultDatabase(number), property);
        }
        Map<String, String> connection = new LinkedHashMap<>();
        for (String setting : Stream.concat(SETTINGS.stream(), APPLICATION_SETTINGS.stream()).toList()) {
            String value = property(number, setting).getOrElse("");
            if (!value.isBlank()) {
                connection.put(setting, fromRoot(setting, value));
            }
        }
        return new Lane(number, connection, property);
    }

    private Provider<String> property(int lane, String setting) {
        return project.getProviders().gradleProperty(property + (lane == 1 ? "" : "lane" + lane + ".") + setting);
    }

    /** The connection of a lane to the build's default database; the settings the build does not state are not in it. */
    private Map<String, String> defaultDatabase(int lane) {
        Map<String, String> connection = new LinkedHashMap<>();
        String user = settings.property("test.database.default.user").getOrNull();
        String account = null;
        if (user != null) {
            account = lane == 1 ? user : settings.property("test.database.default.laneUser").getOrElse("{user}_l{lane}").replace("{user}", user).replace("{lane}", Integer.toString(lane));
        }
        String url = settings.property("test.database.default.url").getOrNull();
        if (url != null && account != null) {
            connection.put("url", url.replace("{account}", account));
        }
        if (account != null) {
            connection.put("user", account);
        }
        String passwordFile = settings.property("test.database.default.passwordFile").getOrNull();
        if (passwordFile != null) {
            connection.put("passwordFile", inRoot(passwordFile));
        }
        String applicationUser = settings.property("test.database.default.applicationUser").getOrNull();
        if (applicationUser != null) {
            connection.put("applicationUser", applicationUser.replace("{lane}", Integer.toString(lane)));
        }
        String applicationPasswordFile = settings.property("test.database.default.applicationPasswordFile").getOrNull();
        if (applicationPasswordFile != null) {
            connection.put("applicationPasswordFile", inRoot(applicationPasswordFile));
        }
        return connection;
    }

    private record RequireConnection(String property, List<String> missing) implements Action<Task> {
        @Override
        public void execute(Task task) {
            if (!missing.isEmpty()) {
                throw new GradleException(task.getName() + " needs a database and none is given: missing " + String.join(", ", missing)
                        + ". Give -P" + property + "url=<jdbc url> -P" + property + "user=<account> -P" + property + "passwordFile=<file>");
            }
        }
    }
}
