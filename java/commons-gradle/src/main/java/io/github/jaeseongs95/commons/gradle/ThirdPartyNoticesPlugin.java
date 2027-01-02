// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.ArrayList;
import java.util.List;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.plugins.JavaPlugin;

/**
 * Registers {@code checkThirdPartyNotices} ({@link CheckThirdPartyNoticesTask}), part of {@code check}. With {@code <prefix>} from {@code commons.propertyPrefix}: {@code <prefix>.notices.license}
 * is the license statement the notices must hold, {@code <prefix>.notices.file} the notices (relative to the root folder, by default {@code THIRD_PARTY_NOTICES.md}) and
 * {@code <prefix>.notices.ownGroups} further groups of the project's own besides its group.
 */
public abstract class ThirdPartyNoticesPlugin implements Plugin<Project> {
    /** Creates the plugin; instantiated by Gradle. */
    public ThirdPartyNoticesPlugin() {
    }

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply(JavaPlugin.class);
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        var check = project.getTasks().register("checkThirdPartyNotices", CheckThirdPartyNoticesTask.class, task -> {
            task.setGroup("verification");
            task.setDescription("Fails when the third-party notices miss a runtime dependency group of the module.");
            task.getNoticesFile().fileValue(project.getRootDir().toPath().resolve(settings.property("notices.file").getOrElse("THIRD_PARTY_NOTICES.md")).toFile());
            task.getLicenseStatement().set(settings.property("notices.license"));
            List<String> own = new ArrayList<>(settings.list("notices.ownGroups", List.of()));
            String group = project.getGroup().toString();
            if (!group.isBlank()) {
                own.add(group);
            }
            task.getOwnGroups().set(own);
            task.getRuntimeGroups().addAll(RuntimeComponents.external(project)
                    .map(ids -> ids.stream().map(ModuleComponentIdentifier::getGroup).toList()));
        });
        project.getTasks().named("check", task -> task.dependsOn(check));
    }
}
