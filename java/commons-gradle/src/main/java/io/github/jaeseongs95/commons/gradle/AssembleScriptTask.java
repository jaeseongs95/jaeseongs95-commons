// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/**
 * Writes one script from a template of the project and fragments of this plugin: the checks that installers and updaters share, as
 * POSIX sh or cmd.exe code. An output whose name ends with {@code .cmd} or {@code .bat} takes the cmd fragments and gets CRLF line
 * ends; every other output takes the sh fragments and gets LF line ends.
 *
 * <p>A line {@code # @include <name>} (sh) or {@code rem @include <name>} (cmd) of the template is replaced by the fragment. The
 * task fails when a listed fragment has no such line, when such a line names a fragment that is not listed, and when a fragment is
 * included twice. The fragments are:
 * <ul>
 * <li>{@code release-names}: whether a text is a repository (owner/name) or a release tag (vX.Y.Z).</li>
 * <li>{@code release-verify} (needs release-names): the signature over SHA256SUMS, the release its first line names, and the
 * digest of each file.</li>
 * <li>{@code plain-path}: refuses a path that crosses a link, and copies a plain file.</li>
 * <li>{@code private-stage}: a temporary folder that only its owner may use and that is removed at the end (in cmd it needs
 * plain-path).</li>
 * <li>{@code release-fetch}: downloads a file of a release into that folder, over HTTPS only.</li>
 * <li>{@code java-opts} (sh): the words of JAVA_OPTS as arguments.</li>
 * <li>{@code http-up} (bash): whether a server on the loopback address answers with status 200.</li>
 * </ul>
 * The head of each fragment states what the script around it has to set. Places written {@code @@NAME@@} in a fragment are filled
 * from {@link #getValues()}: {@code SIGNER}, the identity and namespace of the release signature, which is also the word of the
 * first line of SHA256SUMS; in cmd also {@code P}, the prefix of the variables of the script, {@code SCRIPT}, the name it gives
 * in messages, and {@code STAGE_NAME}, the start of the name of its temporary folder.
 */
@DisableCachingByDefault(because = "joining a few text files is faster than asking the cache")
public abstract class AssembleScriptTask extends DefaultTask {
    private static final Pattern PLACEHOLDER = Pattern.compile("@@([A-Z][A-Z0-9_]*)@@");
    private static final Pattern FRAGMENT = Pattern.compile("[a-z0-9-]+");
    /** A value becomes a part of a script, so it holds nothing that a shell reads as more than a word. */
    private static final Pattern VALUE = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Pattern SH_INCLUDE = Pattern.compile("# @include ([a-z0-9-]+)");
    private static final Pattern CMD_INCLUDE = Pattern.compile("rem @include ([a-z0-9-]+)");
    /** A fragment that calls routines of another one, by the shell and its name. */
    private static final Map<String, String> NEEDS = Map.of("sh/release-verify", "release-names", "cmd/release-verify", "release-names", "cmd/private-stage", "plain-path");

    /** Creates the task; instantiated by Gradle. */
    public AssembleScriptTask() {
    }

    /**
     * The script of the project with its include lines, in UTF-8.
     *
     * @return property holding the file
     */
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getTemplate();

    /**
     * The names of the fragments that the template includes.
     *
     * @return property holding the names
     */
    @Input
    public abstract ListProperty<String> getFragments();

    /**
     * The texts for the places of the fragments: each one has to be used, and each place has to have one.
     *
     * @return property holding the texts by the name of the place
     */
    @Input
    public abstract MapProperty<String, String> getValues();

    /**
     * The script that is written.
     *
     * @return property holding the file
     */
    @OutputFile
    public abstract RegularFileProperty getOutput();

    @TaskAction
    void assemble() {
        Path output = getOutput().get().getAsFile().toPath();
        String name = String.valueOf(output.getFileName()).toLowerCase(Locale.ROOT);
        boolean batch = name.endsWith(".cmd") || name.endsWith(".bat");
        try {
            String template = Files.readString(getTemplate().get().getAsFile().toPath(), StandardCharsets.UTF_8);
            Files.writeString(output, assembled(template, batch, getFragments().get(), getValues().get()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The text of the script: the template with each include line replaced by its fragment, its places filled. */
    static String assembled(String template, boolean batch, List<String> fragments, Map<String, String> values) {
        Map<String, String> texts = texts(batch ? "cmd" : "sh", fragments);
        filled(texts, values);
        Pattern include = batch ? CMD_INCLUDE : SH_INCLUDE;
        Set<String> included = new LinkedHashSet<>();
        List<String> lines = new ArrayList<>();
        for (String line : template.replace("\r\n", "\n").split("\n", -1)) {
            Matcher marker = include.matcher(line);
            if (!marker.matches()) {
                lines.add(line);
                continue;
            }
            String fragment = marker.group(1);
            String text = texts.get(fragment);
            if (text == null) {
                throw new GradleException("the template includes " + fragment + ", which is not among the fragments " + fragments);
            }
            if (!included.add(fragment)) {
                throw new GradleException("the template includes " + fragment + " twice");
            }
            lines.add(text.stripTrailing());
        }
        List<String> unused = texts.keySet().stream().filter(fragment -> !included.contains(fragment)).toList();
        if (!unused.isEmpty()) {
            throw new GradleException("the template has no include line for the fragments " + unused);
        }
        String script = String.join("\n", lines);
        return batch ? script.replace("\n", "\r\n") : script;
    }

    /** The fragments by their names, in the order of the list. */
    private static Map<String, String> texts(String shell, List<String> fragments) {
        Map<String, String> texts = new LinkedHashMap<>();
        for (String fragment : fragments) {
            String needed = NEEDS.get(shell + "/" + fragment);
            if (needed != null && !fragments.contains(needed)) {
                throw new GradleException("the fragment " + fragment + " needs the fragment " + needed);
            }
            if (texts.put(fragment, read(shell, fragment)) != null) {
                throw new GradleException("the fragment " + fragment + " is listed twice");
            }
        }
        return texts;
    }

    private static String read(String shell, String fragment) {
        String resource = "script/" + shell + "/" + fragment + "." + shell;
        try (InputStream stream = FRAGMENT.matcher(fragment).matches() ? AssembleScriptTask.class.getResourceAsStream(resource) : null) {
            if (stream == null) {
                throw new GradleException("there is no " + shell + " fragment " + fragment);
            }
            // The resources have the line ends of the checkout that built the plugin.
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Fills the places of the fragments in {@code texts}. */
    private static void filled(Map<String, String> texts, Map<String, String> values) {
        Set<String> places = new LinkedHashSet<>();
        texts.values().forEach(text -> PLACEHOLDER.matcher(text).results().forEach(place -> places.add(place.group(1))));
        List<String> missing = places.stream().filter(place -> !values.containsKey(place)).toList();
        if (!missing.isEmpty()) {
            throw new GradleException("the fragments need a value for " + missing);
        }
        List<String> unused = values.keySet().stream().filter(value -> !places.contains(value)).sorted().toList();
        if (!unused.isEmpty()) {
            throw new GradleException("no fragment uses the values " + unused);
        }
        values.forEach((place, value) -> {
            if (!VALUE.matcher(value).matches()) {
                throw new GradleException("the value of " + place + " may hold only letters, digits, '.', '_' and '-': " + value);
            }
        });
        texts.replaceAll((fragment, text) -> PLACEHOLDER.matcher(text).replaceAll(place -> values.get(place.group(1))));
    }
}
