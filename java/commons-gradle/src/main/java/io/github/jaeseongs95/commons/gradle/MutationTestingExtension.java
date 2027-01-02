// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

/** The extension {@code mutationTesting}: what a module states about its mutation runs. */
public abstract class MutationTestingExtension {
    /** Creates the extension; instantiated by Gradle. */
    public MutationTestingExtension() {
    }

    /**
     * The version of PIT, by default the version {@code pit} of the configured version catalog.
     *
     * @return property holding the version
     */
    public abstract Property<String> getPitestVersion();

    /**
     * The version of pitest-junit5-plugin, by default the version {@code pitJunit5} of the configured version catalog.
     *
     * @return property holding the version
     */
    public abstract Property<String> getJunit5PluginVersion();

    /**
     * The mutant JVMs at a time: by default 2, and 1 on a module of database tests. Every one is a further JVM with the heap of a test JVM.
     *
     * @return property holding the number, at least 1
     */
    public abstract Property<Integer> getThreads();

    /**
     * The source sets whose tests kill the mutants, by default {@code test}. The mutant JVMs get the system properties and JVM arguments of the Test task of the same name and of the
     * test suites of the module.
     *
     * @return property holding the source set names
     */
    public abstract ListProperty<String> getTestSourceSets();
}
