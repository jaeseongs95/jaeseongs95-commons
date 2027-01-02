// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.Collection;
import org.gradle.api.Action;
import org.gradle.api.NamedDomainObjectProvider;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.api.attributes.Category;
import org.gradle.api.model.ObjectFactory;

/**
 * What a module gives to other projects of the build besides its jar, and how they take it: a consumable configuration on one side, a resolvable one on the other, matched by attributes, so that
 * no project names a task or a build folder of another
 * (<a href="https://docs.gradle.org/current/userguide/how_to_share_outputs_between_projects.html">Gradle, sharing outputs between projects</a>).
 * {@link CoveragePlugin} offers the coverage of a module and {@link TestSuites} its test tasks.
 */
public final class ModuleOutputs {
    /** The attribute that names which kind of shared output a configuration carries. */
    static final Attribute<String> OUTPUT_KIND = Attribute.of("io.github.jaeseongs95.commons.output", String.class);
    /** The category of the configurations offered by {@link #offer}. */
    static final String OUTPUT_CATEGORY = "commons-output";
    /** The folder of a module's own compiled main classes, offered as a secondary variant on {@code runtimeElements}. */
    static final String MAIN_CLASSES = "commons-main-classes";
    /** The source folders of a module's main Java sources, offered as a secondary variant on {@code runtimeElements}. */
    public static final String MAIN_SOURCES = "commons-main-sources";
    /** The files JaCoCo writes while the module's test tasks run. They carry no test task, so that a report reads the data there is and starts no test;
     * the one task they carry does nothing and only tells the module that its coverage is read ({@link Coverage}). */
    public static final String COVERAGE_DATA = "commons-coverage-data";
    /** The folder where JaCoCo writes by default ({@code build/jacoco}), for a report of the whole build, which also takes the files there that no suite of this run writes (another database
     * product's run, the builds a test started). It carries what {@link #COVERAGE_DATA} carries. */
    public static final String COVERAGE_FOLDER = "commons-coverage-folder";
    /** The folder of a module's compiled main classes, for a report of the whole build. */
    public static final String COVERAGE_CLASSES = "commons-coverage-classes";
    /** The source folders of a module's main Java sources, for a report of the whole build. */
    public static final String COVERAGE_SOURCES = "commons-coverage-sources";
    /** The test tasks of a module ({@link TestSuites#tasks()}), for a task that must only run after them. */
    public static final String TEST_TASKS = "commons-test-tasks";

    /** The test tasks of a module that run beside other tasks, which a split that runs alone comes after ({@link TestSuites.Split#alone}). */
    static final String SHARED_TESTS = "commons-shared-tests";

    private ModuleOutputs() {
    }

    /** Offers an output of this project under one of the kinds above. */
    static void offer(Project project, String name, String kind, Action<? super Configuration> artifacts) {
        project.getConfigurations().register(name, configuration -> {
            configuration.setCanBeResolved(false);
            configuration.setCanBeConsumed(true);
            configuration.attributes(attributes -> ofKind(attributes, project.getObjects(), kind));
            artifacts.execute(configuration);
        });
    }

    /**
     * The outputs of one kind of some projects of the build.
     *
     * @param project the project that reads them
     * @param name the name of the resolvable configuration made for them
     * @param kind one of the kinds above
     * @param projectPaths the paths of the projects that offer them
     * @return the resolvable configuration that collects the outputs of those projects
     */
    public static NamedDomainObjectProvider<Configuration> take(Project project, String name, String kind, Collection<String> projectPaths) {
        var modules = project.getConfigurations().register(name + "Modules", scope -> {
            scope.setCanBeResolved(false);
            scope.setCanBeConsumed(false);
            projectPaths.forEach(path -> scope.getDependencies().add(project.getDependencyFactory().createProjectDependency(path)));
        });
        return project.getConfigurations().register(name, configuration -> {
            configuration.setCanBeResolved(true);
            configuration.setCanBeConsumed(false);
            configuration.extendsFrom(modules.get());
            configuration.attributes(attributes -> ofKind(attributes, project.getObjects(), kind));
        });
    }

    /** The attributes of a kind. */
    static void ofKind(AttributeContainer attributes, ObjectFactory objects, String kind) {
        attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, OUTPUT_CATEGORY));
        attributes.attribute(OUTPUT_KIND, kind);
    }
}
