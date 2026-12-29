// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.Collection;
import org.gradle.api.Action;
import org.gradle.api.NamedDomainObjectProvider;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ConsumableConfiguration;
import org.gradle.api.artifacts.ResolvableConfiguration;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.attributes.Usage;
import org.gradle.api.attributes.VerificationType;
import org.gradle.api.model.ObjectFactory;

/**
 * What a module gives to other projects of the build besides its jar, and how they take it: a consumable configuration on one side, a resolvable one on the other, matched by attributes, so that
 * no project names a task or a build folder of another
 * (<a href="https://docs.gradle.org/current/userguide/how_to_share_outputs_between_projects.html">Gradle, sharing outputs between projects</a>). The kinds are values of
 * {@link VerificationType}; {@link JavaConventionsPlugin} offers all of them in every module.
 */
public final class ModuleOutputs {
    /** The folder of a module's own compiled classes, without those of its test fixtures. */
    static final String MAIN_CLASSES = "commons-main-classes";
    /** The folders of the compiled classes of a module's tests and test fixtures. */
    public static final String TEST_CLASSES = "commons-test-classes";
    /** The files JaCoCo writes while the module's test tasks run. They carry no test task, so that a report reads the data there is and starts no test;
     * the one task they carry does nothing and only tells the module that its coverage is read ({@link Coverage}). */
    public static final String COVERAGE_DATA = "commons-coverage-data";
    /** The same files with the test tasks that write them, for a task that must only run after them. */
    public static final String COVERAGE_TASKS = "commons-coverage-tasks";

    private ModuleOutputs() {
    }

    /** Offers an output of this project under one of the kinds above. */
    static NamedDomainObjectProvider<ConsumableConfiguration> offer(Project project, String name, String kind, Action<? super ConsumableConfiguration> artifacts) {
        return project.getConfigurations().consumable(name, configuration -> {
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
     */
    public static NamedDomainObjectProvider<ResolvableConfiguration> take(Project project, String name, String kind, Collection<String> projectPaths) {
        var modules = project.getConfigurations().dependencyScope(name + "Modules",
                scope -> projectPaths.forEach(path -> scope.getDependencies().add(project.getDependencyFactory().createProjectDependency(path))));
        return project.getConfigurations().resolvable(name, configuration -> {
            configuration.extendsFrom(modules.get());
            configuration.attributes(attributes -> ofKind(attributes, project.getObjects(), kind));
        });
    }

    /**
     * The folders of the compiled main classes of the dependencies declared in the configuration {@code <name>Modules}, which is made too: the {@code classes} variant the Java plugin offers next
     * to a library's jar. It takes the declared projects themselves and nothing they depend on.
     */
    public static NamedDomainObjectProvider<ResolvableConfiguration> classes(Project project, String name) {
        var modules = project.getConfigurations().dependencyScope(name + "Modules");
        ObjectFactory objects = project.getObjects();
        return project.getConfigurations().resolvable(name, configuration -> {
            configuration.extendsFrom(modules.get());
            configuration.setTransitive(false);
            configuration.attributes(attributes -> attributes
                    .attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, Category.LIBRARY))
                    .attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.class, Usage.JAVA_RUNTIME))
                    .attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.class, LibraryElements.CLASSES)));
        });
    }

    /** The attributes of a kind. */
    static void ofKind(AttributeContainer attributes, ObjectFactory objects, String kind) {
        attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, Category.VERIFICATION));
        attributes.attribute(VerificationType.VERIFICATION_TYPE_ATTRIBUTE, objects.named(VerificationType.class, kind));
    }
}
