// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/** Fails when the notices file misses the license statement of the project or a group of an external runtime dependency of the module. */
public abstract class CheckThirdPartyNoticesTask extends DefaultTask {
    /** Creates the task; instantiated by Gradle. */
    public CheckThirdPartyNoticesTask() {
    }

    /**
     * The notices.
     *
     * @return property holding the file
     */
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getNoticesFile();

    /**
     * The groups of the external libraries on the runtime class path.
     *
     * @return property holding the groups
     */
    @Input
    public abstract SetProperty<String> getRuntimeGroups();

    /**
     * The groups of the project's own libraries, which need no notice.
     *
     * @return property holding the groups
     */
    @Input
    public abstract SetProperty<String> getOwnGroups();

    /**
     * The text by which the notices state the license of the project, such as its SPDX identifier. The task fails without one.
     *
     * @return property holding the text
     */
    @Input
    @Optional
    public abstract Property<String> getLicenseStatement();

    @TaskAction
    void verify() {
        String license = getLicenseStatement().getOrNull();
        if (license == null || license.isBlank()) {
            throw new GradleException("the check of the notices needs the license statement of the project: give -P<prefix>.notices.license");
        }
        String name = getNoticesFile().get().getAsFile().getName();
        String content;
        try {
            content = Files.readString(getNoticesFile().get().getAsFile().toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!content.contains(license)) {
            throw new GradleException(name + " must state the project license " + license);
        }
        Set<String> own = getOwnGroups().get();
        List<String> missing = getRuntimeGroups().get().stream().sorted().filter(group -> !own.contains(group) && !names(content, group)).toList();
        if (!missing.isEmpty()) {
            throw new GradleException(name + " is missing runtime dependency groups: " + missing);
        }
    }

    /** Whether the text holds the group as a name of its own, and not only as a part of a longer group ({@code org.a} in {@code org.a.b}). */
    static boolean names(String content, String group) {
        return Pattern.compile("(?<![\\w.-])" + Pattern.quote(group) + "(?![\\w-]|\\.\\w)").matcher(content).find();
    }
}
