// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.plugins.JavaPlugin;

/**
 * Mutation testing (PIT, <a href="https://github.com/szpak/gradle-pitest-plugin/blob/master/README.md">gradle-pitest-plugin</a>) of a module with the Java plugin. The PIT plugin is applied
 * only when a build asks for it, by naming the task {@code pitest} (in full) or with {@code -Ppitest=true}, so an ordinary build neither configures nor resolves it. This library does not
 * bring the PIT plugin: the build puts {@code info.solidsoft.pitest} on its class path (in the {@code plugins} block, with {@code apply false}). The mutants of a module are run by the tests
 * its suites run: those of the source sets of {@link MutationTestingExtension#getTestSourceSets()}, less the tags no suite of the module runs.
 * <ul>
 * <li>The mutated classes are the module's own and those of every module of this build its tests run (the project components of the test runtime class path), and their sources are given so
 * that the report shows them.</li>
 * <li>A mutant JVM (a minion) is started by the PIT JVM of the task and inherits its environment, which is isolated as a test JVM's is ({@link TestIsolation}). A system property is not
 * inherited, so the minion gets, as JVM arguments, the system properties, JVM arguments and argument providers of the suites (less the JaCoCo agent), with the isolated folders of this
 * task in place of theirs, and the heap of a test JVM.</li>
 * <li>On a module of database tests the mutants run one at a time by default (one database, one test class after the other), on the lane of {@code databaseTest}; elsewhere two at a
 * time.</li>
 * <li>With the heap ledger applied, the task reserves the heap of its JVM and of every minion and its child JVMs ({@link HeapLedgerPlugin#claim}).</li>
 * <li>{@code -Ppitest.targetClasses} and {@code -Ppitest.targetTests} (comma separated globs) narrow what is mutated and which tests run, and {@code -Ppitest.features} names PIT features
 * (such as {@code +EXPORT}).</li>
 * <li>{@code <prefix>.pitest.classes} (comma separated globs, {@code <prefix>} is {@code commons.propertyPrefix}) names what a run mutates and tests when the command line does not, and
 * {@code <prefix>.pitest.excludedTags} the tags that no mutant run takes (measurements, tests of a built distribution, paid calls). Without the former the PIT plugin takes the
 * project's group.</li>
 * </ul>
 * The reports are build/reports/pitest (mutations.xml and HTML, no time stamp folder).
 */
public abstract class MutationTestingPlugin implements Plugin<Project> {
    private static final String EXTENSION = "mutationTesting";
    private static final String PITEST_PLUGIN_CLASS = "info.solidsoft.gradle.pitest.PitestPlugin";

    /** Creates the plugin; instantiated by Gradle. */
    public MutationTestingPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        MutationTestingExtension extension = project.getExtensions().create(EXTENSION, MutationTestingExtension.class);
        extension.getPitestVersion().convention(project.provider(() -> version(project, "pit")));
        extension.getJunit5PluginVersion().convention(project.provider(() -> version(project, "pitJunit5")));
        // Guards memory: every thread is one more minion JVM with the heap of a test JVM.
        extension.getThreads().convention(2);
        project.getPluginManager().withPlugin(DatabaseTestsPlugin.ID, _ -> extension.getThreads().convention(1));
        extension.getTestSourceSets().convention(List.of("test"));
        if (!requested(project)) {
            return;
        }
        try {
            Class.forName(PITEST_PLUGIN_CLASS, false, MutationTestingPlugin.class.getClassLoader());
        } catch (ClassNotFoundException absent) {
            throw new GradleException("mutation testing needs the Gradle plugin info.solidsoft.pitest on the class path of the build: declare it in the plugins block with apply false", absent);
        }
        PitestWiring.wire(project, extension);
    }

    /** Whether this build asks for a mutation run. */
    private static boolean requested(Project project) {
        return project.getGradle().getStartParameter().getTaskNames().stream().anyMatch(name -> name.equals("pitest") || name.endsWith(":pitest"))
                || project.getProviders().gradleProperty("pitest").map(value -> value.equalsIgnoreCase("true")).getOrElse(false);
    }

    private static String version(Project project, String alias) {
        VersionCatalog libs = JavaConventionsPlugin.catalog(project);
        return libs.findVersion(alias).orElseThrow(() -> new IllegalStateException("Version catalog '" + libs.getName() + "' has no version " + alias)).getRequiredVersion();
    }
}
