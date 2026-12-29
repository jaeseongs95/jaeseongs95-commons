// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.DependencyConstraint;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.artifacts.result.DependencyResult;
import org.gradle.api.artifacts.result.ResolvedComponentResult;
import org.gradle.api.artifacts.result.ResolvedDependencyResult;
import org.gradle.api.artifacts.result.ResolvedVariantResult;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.api.attributes.Category;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.TaskAction;
import org.jspecify.annotations.Nullable;

/**
 * Fails when a module declares a version for a library that a BOM it applies already manages. A Spring Boot release is a curated set of dependency versions (Spring Boot reference, Dependency
 * Management: "you do not need to provide a version"), and so are the sets of Spring AI and Jackson. What a BOM manages is what Gradle read from it, the BOMs it imports included: the
 * constraints a platform brings into the class paths of the module, one for each library that is on them.
 *
 * <p>The one exception is a version chosen to leave a published vulnerability, when no release of the BOM is without it yet: the declaration says so with {@code because("CVE-...")}, so the reason
 * stays where the version is and the line can go when the BOM catches up.
 */
@DisableCachingByDefault(because = "It only checks its inputs and writes no output that a cache could keep")
public abstract class CheckManagedVersionsTask extends DefaultTask {
    private static final Pattern CVE_REASON = Pattern.compile("CVE-[0-9]{4}-[0-9]{4,}\\b");

    /** The reason of every dependency and constraint the module declares with a version, by {@code group:name:version}; an empty text when it gives none. */
    @Input
    public abstract MapProperty<String, String> getDeclared();

    /** The resolved class paths of the module, each by its root. */
    @Input
    public abstract ListProperty<ResolvedComponentResult> getClassPaths();

    /** Reads the declarations of all configurations of the project and the graphs of those among {@code classPaths} it has, when the task is about to run. */
    void read(Project project, Collection<String> classPaths) {
        getDeclared().set(project.getProviders().provider(() -> declaredVersions(project.getConfigurations())));
        for (String name : classPaths) {
            getClassPaths().add(project.getConfigurations().named(name).flatMap(classPath -> classPath.getIncoming().getResolutionResult().getRootComponent()));
        }
    }

    @TaskAction
    public void check() {
        List<String> problems = problems(getDeclared().get(), managed(getClassPaths().get()));
        if (!problems.isEmpty()) {
            throw new GradleException("A version is stated although a BOM manages the library; leave the version out, or give the CVE it is there for with because(\"CVE-...\"):\n - "
                    + String.join("\n - ", problems));
        }
    }

    static Map<String, String> declaredVersions(Iterable<Configuration> configurations) {
        Map<String, String> declared = new TreeMap<>();
        for (Configuration configuration : configurations) {
            configuration.getDependencies().withType(ExternalModuleDependency.class).forEach(dependency -> {
                if (!isPlatform(dependency.getAttributes())) {
                    put(declared, dependency.getGroup(), dependency.getName(), dependency.getVersion(), dependency.getReason());
                }
            });
            for (DependencyConstraint constraint : configuration.getDependencyConstraints()) {
                if (!isPlatform(constraint.getAttributes())) {
                    put(declared, constraint.getGroup(), constraint.getName(), constraint.getVersion(), constraint.getReason());
                }
            }
        }
        return declared;
    }

    private static void put(Map<String, String> declared, @Nullable String group, String name, @Nullable String version, @Nullable String reason) {
        if (version != null && !version.isEmpty()) {
            // A version that one configuration gives a reason for and another does not is without one: the empty text sorts first.
            declared.merge(group + ":" + name + ":" + version, reason == null ? "" : reason, (one, other) -> one.compareTo(other) < 0 ? one : other);
        }
    }

    /** The libraries, as {@code group:name}, for which a platform of the graphs has a constraint. */
    static Set<String> managed(Collection<ResolvedComponentResult> roots) {
        Set<String> managed = new HashSet<>();
        Set<ResolvedComponentResult> seen = new HashSet<>();
        Deque<ResolvedComponentResult> open = new ArrayDeque<>(roots);
        while (!open.isEmpty()) {
            ResolvedComponentResult component = open.pop();
            if (!seen.add(component)) {
                continue;
            }
            boolean platform = component.getVariants().stream().map(ResolvedVariantResult::getAttributes).anyMatch(CheckManagedVersionsTask::isPlatform);
            for (DependencyResult dependency : component.getDependencies()) {
                if (platform && dependency.isConstraint() && dependency.getRequested() instanceof ModuleComponentSelector library) {
                    managed.add(library.getGroup() + ":" + library.getModule());
                }
                if (dependency instanceof ResolvedDependencyResult resolved) {
                    open.push(resolved.getSelected());
                }
            }
        }
        return managed;
    }

    static List<String> problems(Map<String, String> declared, Set<String> managed) {
        Set<String> problems = new TreeSet<>();
        declared.forEach((library, reason) -> {
            if (managed.contains(library.substring(0, library.lastIndexOf(':'))) && !CVE_REASON.matcher(reason).lookingAt()) {
                problems.add(library);
            }
        });
        return List.copyOf(problems);
    }

    /** Whether the attributes are those of a BOM. The value is compared as text: a resolved graph holds the attribute as a text, a declaration as a {@link Category}. */
    private static boolean isPlatform(AttributeContainer attributes) {
        return attributes.keySet().stream().filter(attribute -> attribute.getName().equals(Category.CATEGORY_ATTRIBUTE.getName()))
                .map(attribute -> String.valueOf(attributes.getAttribute(attribute)))
                .anyMatch(value -> value.equals(Category.REGULAR_PLATFORM) || value.equals(Category.ENFORCED_PLATFORM));
    }
}
