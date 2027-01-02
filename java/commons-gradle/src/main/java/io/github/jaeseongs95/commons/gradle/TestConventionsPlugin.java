// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import java.util.concurrent.Callable;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.testing.Test;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;

/**
 * The settings of every test JVM of a module, for a build that states its own dependencies ({@code java-conventions} applies this plugin): the JUnit Platform, classes and methods in a random
 * order ({@link RandomTestOrder}), one zone and UTF-8, and a summary of the run. {@code <prefix>} is the Gradle property {@code commons.propertyPrefix}, by default {@code commons}:
 * <ul>
 * <li>{@code <prefix>.test.timeZone}: the zone of the test JVMs, by default {@code UTC}.</li>
 * <li>{@code <prefix>.test.seed}: runs the random test order of that seed again.</li>
 * <li>{@code <prefix>.test.forks}: the test JVMs of each Test task at the same time; it goes before what a suite or the database tests state.</li>
 * <li>{@code <prefix>.test.cpus}: the processors a test JVM sees; all of them when not given.</li>
 * <li>{@code <prefix>.test.heap}, {@code .test.childHeap}: the heap of a test JVM and of the JVMs it starts, sizes such as {@code 512m}.</li>
 * <li>{@code <prefix>.test.failFast}: {@code true} stops a task at its first failure.</li>
 * <li>{@code <prefix>.test.concurrentClasses}: {@code processors} or a number of threads that run test classes at the same time ({@link ConcurrentClasses}), none by default.</li>
 * <li>{@code <prefix>.test.measurementTasks}: Test tasks that measure and so keep the processors of the machine, none by default.</li>
 * </ul>
 */
public abstract class TestConventionsPlugin implements Plugin<Project> {
    /** Creates the plugin; instantiated by Gradle. */
    public TestConventionsPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        TestSuites suites = TestSuites.of(project);
        ProviderFactory providers = project.getProviders();
        HeapSizes sizes = HeapSizes.of(providers);
        Provider<TestSummaryService> summary = project.getGradle().getSharedServices().registerIfAbsent("testSummaryService", TestSummaryService.class, _ -> { });
        ConsumerSettings settings = new ConsumerSettings(providers);
        List<String> measurementTasks = settings.list("test.measurementTasks", List.of());
        boolean failFast = settings.flag("test.failFast", false);
        String timeZone = settings.property("test.timeZone").getOrElse("UTC");
        String concurrent = settings.property("test.concurrentClasses").getOrNull();
        Integer threads = concurrent == null || "processors".equals(concurrent) ? null : settings.positiveInt("test.concurrentClasses", 1);
        Integer processors = settings.property("test.cpus").isPresent() ? settings.positiveInt("test.cpus", 1) : null;
        project.getTasks().withType(Test.class).configureEach(test -> {
            test.useJUnitPlatform();
            RandomTestOrder.apply(project, test);
            // One zone and one encoding on every machine, so that a test does not pass by where it ran.
            test.jvmArgs("-Duser.timezone=" + timeZone, "-Dfile.encoding=UTF-8");
            if (threads != null) {
                ConcurrentClasses.fixed(test, threads);
            } else if (concurrent != null) {
                ConcurrentClasses.perProcessor(test);
            }
            suites.forks(test, null);
            // The heap of a test JVM, when it is stated. The same value goes to the test JVM, so that a test checks the heap against what the build stated, not against a copy of it.
            if (sizes.stated().isPresent()) {
                test.setMaxHeapSize(sizes.stated().get());
                test.systemProperty(settings.name("test.statedHeap"), sizes.stated().get());
            }
            // -P<prefix>.test.cpus=<n> states the processors a test JVM sees; without it the JVM sees them all.
            if (processors != null && !measurementTasks.contains(test.getName())) {
                test.jvmArgs("-XX:ActiveProcessorCount=" + processors);
            }
            // The child JVMs a test starts with java itself get -Xmx from this property. The heap ledger counts two of them at once per test JVM, or the stated floor when that is more
            // (HeapLedgerPlugin).
            test.systemProperty(settings.name("test.childHeap"), sizes.child().get());
            // Tests that start real processes use the same classes.
            test.getJvmArgumentProviders().add(new ClasspathArgument(settings.name("test.classpath"), project.files((Callable<?>) test::getClasspath)));
            test.getJvmArgumentProviders().add(MockitoAgent.on(project.files((Callable<?>) test::getClasspath)));
            test.setFailFast(failFast);
            test.usesService(summary);
            test.addTestListener(new TestSummaryService.Counter(test.getPath(), summary));
            test.testLogging(logging -> {
                logging.events("failed");
                logging.setExceptionFormat(TestExceptionFormat.FULL);
            });
        });
    }
}
