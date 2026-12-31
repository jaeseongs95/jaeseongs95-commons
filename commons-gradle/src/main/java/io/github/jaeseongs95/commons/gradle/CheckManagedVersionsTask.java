// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.DependencyConstraint;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.api.artifacts.VersionConstraint;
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
import org.gradle.work.DisableCachingByDefault;
import org.jspecify.annotations.Nullable;

/**
 * Fails when a module declares a version for a library that a BOM it applies already manages. A Spring Boot release is a curated set of dependency versions (Spring Boot reference, Dependency
 * Management: "you do not need to provide a version"), and so are other imported or companion BOMs such as Jackson. What a BOM manages is what Gradle read from it, the BOMs it imports included: the
 * constraints a platform brings into the class paths of the module, one for each library that is on them.
 *
 * <p>The one exception is a version chosen to leave a published vulnerability, when no release of the BOM is without it yet: the declaration says so with {@code because("CVE-...")}, so the reason
 * stays where the version is and the line can go when the BOM catches up.
 */
@DisableCachingByDefault(because = "It only checks its inputs and writes no output that a cache could keep")
public abstract class CheckManagedVersionsTask extends DefaultTask {
    private static final Pattern CVE_REASON = Pattern.compile("CVE-[0-9]{4}-[0-9]{4,}\\b");

    /** Creates the task; instantiated by Gradle. */
    public CheckManagedVersionsTask() {
    }

    /**
     * The reason of every dependency and constraint the module declares with a version, by {@code group:name:version}; an empty text when it gives none.
     *
     * @return map property from declared dependency coordinates with version to its stated reason
     */
    @Input
    public abstract MapProperty<String, String> getDeclared();

    /**
     * The resolved class paths of the module, each by its root.
     *
     * @return list property of resolved root components for the inspected configurations
     */
    @Input
    public abstract ListProperty<ResolvedComponentResult> getClassPaths();

    /** Reads the declarations of all configurations of the project and the graphs of those among {@code classPaths} it has, when the task is about to run. */
    void read(Project project, Collection<String> classPaths) {
        getDeclared().set(project.getProviders().provider(() -> declaredVersions(project.getConfigurations())));
        for (String name : classPaths) {
            getClassPaths().add(project.getConfigurations().named(name).flatMap(classPath -> classPath.getIncoming().getResolutionResult().getRootComponent()));
        }
    }

    /** Verifies that no declared dependency repeats a BOM-managed version without a CVE reason, failing the build otherwise. */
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
                    put(declared, dependency.getGroup(), dependency.getName(), declaredConstraint(dependency.getVersionConstraint(), dependency.getVersion()), dependency.getReason());
                }
            });
            for (DependencyConstraint constraint : configuration.getDependencyConstraints()) {
                if (!isPlatform(constraint.getAttributes())) {
                    put(declared, constraint.getGroup(), constraint.getName(), declaredConstraint(constraint.getVersionConstraint(), constraint.getVersion()), constraint.getReason());
                }
            }
        }
        return declared;
    }

    private static @Nullable String declaredConstraint(VersionConstraint constraint, @Nullable String fallback) {
        List<String> parts = new ArrayList<>();
        if (!constraint.getStrictVersion().isEmpty()) {
            parts.add("strict=" + constraint.getStrictVersion());
        } else if (!constraint.getRequiredVersion().isEmpty()) {
            parts.add(constraint.getRequiredVersion());
        }
        if (!constraint.getPreferredVersion().isEmpty()) {
            parts.add("prefer=" + constraint.getPreferredVersion());
        }
        if (!constraint.getRejectedVersions().isEmpty()) {
            parts.add("reject=" + String.join(",", constraint.getRejectedVersions()));
        }
        if (!parts.isEmpty()) {
            return String.join(";", parts);
        }
        return fallback;
    }

    private static void put(Map<String, String> declared, @Nullable String group, String name, @Nullable String version, @Nullable String reason) {
        if (version != null && !version.isEmpty()) {
            String normalized = reason == null ? "" : reason;
            // A version that any configuration declares without a CVE reason must still be reported as a problem.
            declared.merge(group + ":" + name + ":" + version, normalized, (one, other) -> {
                boolean oneCve = CVE_REASON.matcher(one).lookingAt();
                boolean otherCve = CVE_REASON.matcher(other).lookingAt();
                if (oneCve != otherCve) {
                    return oneCve ? other : one;
                }
                return one.compareTo(other) < 0 ? one : other;
            });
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
            int firstColon = library.indexOf(':');
            int secondColon = firstColon < 0 ? -1 : library.indexOf(':', firstColon + 1);
            String coordinates = secondColon < 0 ? library : library.substring(0, secondColon);
            if (managed.contains(coordinates) && !CVE_REASON.matcher(reason).lookingAt()) {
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
