// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.TaskAction;

/**
 * Fails when a forbidden artifact or project is on the runtime class path of the module. A rule is a group, or one module as {@code group:module}. A forbidden group covers its subgroups
 * ({@code org.a} forbids {@code org.a.b}); an allowed group covers itself only. An allowed module wins over every forbidden rule, and an allowed group over a forbidden group, but not over a
 * forbidden module. A task with neither a forbidden rule nor a forbidden project checks nothing and fails.
 */
public abstract class VerifyRuntimeClasspathTask extends DefaultTask {
    private static final Pattern RULE = Pattern.compile("[A-Za-z0-9_.-]+(:[A-Za-z0-9_.-]+)?");

    /** Creates the task; instantiated by Gradle. */
    public VerifyRuntimeClasspathTask() {
    }

    /**
     * The name of the module in the message.
     *
     * @return property holding the name
     */
    @Input
    public abstract Property<String> getModuleName();

    /**
     * {@code group:name:version} of every external artifact on the runtime class path.
     *
     * @return property holding the coordinates
     */
    @Input
    public abstract SetProperty<String> getRuntimeArtifacts();

    /**
     * The paths of the projects of the build on the runtime class path.
     *
     * @return property holding the paths
     */
    @Input
    public abstract SetProperty<String> getRuntimeProjects();

    /**
     * The forbidden groups and modules.
     *
     * @return property holding the rules
     */
    @Input
    public abstract SetProperty<String> getForbidden();

    /**
     * The groups and modules this module may have although a forbidden rule covers them.
     *
     * @return property holding the rules
     */
    @Input
    public abstract SetProperty<String> getAllowed();

    /**
     * The paths of the projects that no runtime class path may hold, such as a module of test support.
     *
     * @return property holding the paths
     */
    @Input
    public abstract SetProperty<String> getForbiddenProjects();

    /**
     * Gradle provider factory, which gives the names of the properties that state the rules.
     *
     * @return injected Gradle provider factory
     */
    @Inject
    protected abstract ProviderFactory getProviders();

    @TaskAction
    void verify() {
        Set<String> forbidden = rules(getForbidden().get());
        Set<String> allowed = rules(getAllowed().get());
        String module = getModuleName().get();
        if (forbidden.isEmpty() && getForbiddenProjects().get().isEmpty()) {
            ConsumerSettings settings = new ConsumerSettings(getProviders());
            throw new GradleException(module + " has no rule of the run time class path, so nothing would be refused: state " + settings.name("runtimeClasspath.forbidden") + " or "
                    + settings.name("runtimeClasspath.forbiddenProjects"));
        }
        List<String> problems = new ArrayList<>(getRuntimeArtifacts().get().stream().sorted()
                .filter(coordinates -> isForbidden(coordinates, forbidden, allowed))
                .map(coordinates -> module + ": " + coordinates)
                .toList());
        Set<String> forbiddenProjects = getForbiddenProjects().get();
        getRuntimeProjects().get().stream().sorted().filter(forbiddenProjects::contains).forEach(path -> problems.add(module + ": project " + path));
        if (!problems.isEmpty()) {
            throw new GradleException("forbidden runtime dependencies: " + problems);
        }
    }

    private static Set<String> rules(Set<String> rules) {
        for (String rule : rules) {
            if (!RULE.matcher(rule).matches()) {
                throw new GradleException("a runtime class path rule is a group or group:module, not '" + rule + "'");
            }
        }
        return rules;
    }

    private static boolean isForbidden(String coordinates, Set<String> forbidden, Set<String> allowed) {
        String group = coordinates.substring(0, coordinates.indexOf(':'));
        int end = coordinates.indexOf(':', group.length() + 1);
        String module = end < 0 ? coordinates : coordinates.substring(0, end);
        if (allowed.contains(module)) {
            return false;
        }
        if (forbidden.contains(module)) {
            return true;
        }
        return !allowed.contains(group) && forbidden.stream().anyMatch(rule -> group.equals(rule) || group.startsWith(rule + "."));
    }
}
