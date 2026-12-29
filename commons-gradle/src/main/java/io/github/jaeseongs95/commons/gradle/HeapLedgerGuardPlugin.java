// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import javax.inject.Inject;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Task;
import org.gradle.api.initialization.Settings;
import org.gradle.api.provider.ProviderFactory;

/**
 * Applied by the settings of the build: with the heap ledger on, it refuses a build that runs a task that starts a JVM in a project without {@link HeapLedgerPlugin}, because its heap would
 * be reserved by nothing. Every task wired by {@link HeapLedgerPlugin} carries a marker property, so the settings plugin verifies the ready task graph without touching other projects'
 * models.
 */
public abstract class HeapLedgerGuardPlugin implements Plugin<Settings> {
    /** Creates the plugin; instantiated by Gradle. */
    public HeapLedgerGuardPlugin() {
    }

    /**
     * The provider factory used to read whether the heap ledger is enabled.
     *
     * @return injected Gradle provider factory
     */
    @Inject
    protected abstract ProviderFactory getProviders();

    @Override
    public void apply(Settings settings) {
        if (!HeapLedgerPlugin.isOn(getProviders())) {
            return;
        }
        settings.getGradle().getTaskGraph().whenReady(graph -> {
            for (Task task : graph.getAllTasks()) {
                if (HeapLedgerPlugin.startsJvm(task) && !HeapLedgerPlugin.isGuarded(task)) {
                    throw new GradleException("The heap ledger is on and " + task.getPath() + " starts a JVM, but its project does not apply the plugin " + HeapLedgerPlugin.ID);
                }
            }
        });
    }
}
