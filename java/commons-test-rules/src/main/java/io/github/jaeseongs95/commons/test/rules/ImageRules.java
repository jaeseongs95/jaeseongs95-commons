// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Every image that a Dockerfile, a Compose file or a workflow names is fixed by its digest, so a moved tag cannot change what
 * runs. The files are read as text: a Dockerfile by its {@code # syntax}, {@code ARG ..IMAGE=} and {@code FROM} lines, a YAML file
 * by the values of its keys {@code image}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ImageRules {

    private static final Pattern PINNED = Pattern.compile("[^\\s@]+@sha256:[0-9a-f]{64}");
    private static final Pattern DOCKERFILE_IMAGE =
            Pattern.compile("(?mi)^(?:# syntax=|ARG \\w*IMAGE=|FROM (?:--\\S+ )*)(?<image>\\S+)");
    private static final Pattern STAGE = Pattern.compile("(?mi)^FROM .+ AS (\\S+)$");
    private static final Pattern YAML_IMAGE = Pattern.compile("(?m)(?:^[ \\t]*(?:-[ \\t]+)?|[{,][ \\t]*)[\"']?image[\"']?"
            + "[ \\t]*:[ \\t]+(?<image>\"[^\"\\n]*\"|'[^'\\n]*'|\\$\\{[^}\\n]*}[^\\s,}#]*|[^\\s,}#][^\\s,}]*)");
    /** An {@code image} key with nothing but a comment behind it: its value, if it has one, is on a later line. */
    private static final Pattern IMAGE_WITHOUT_VALUE = Pattern.compile(
            "(?m)(?:^[ \\t]*(?:-[ \\t]+)?|[{,][ \\t]*)[\"']?(?<key>image)[\"']?[ \\t]*:[ \\t]*(?:#.*)?$");
    private static final Pattern COMMENT_LINE = Pattern.compile("(?m)^[ \\t]*#.*$");
    /** A variable of a Compose file that has a default, or that must be set. */
    private static final Pattern VARIABLE_WITH_DEFAULT = Pattern.compile("\\$\\{\\w+:-(?<image>[^}]+)}");
    private static final Pattern REQUIRED_VARIABLE = Pattern.compile("\\$\\{\\w+:\\?[^}]*}");

    /**
     * The images that are not fixed by a digest. In a Dockerfile, a stage of its own, {@code scratch} and an image argument are
     * no image name. In a YAML file, a variable that must be set is fixed, and one with a default is when its default is; a key
     * {@code image} whose value is not on its line is reported, because what it names is not read.
     *
     * @param files Dockerfiles ({@code Dockerfile*}, {@code Containerfile*}, {@code *.dockerfile}) and YAML files
     *              ({@code *.yml}, {@code *.yaml}), at least one
     * @return one text per image, as {@code file:line: image}
     * @throws IllegalArgumentException when no file is given or a file is of neither kind
     * @throws UncheckedIOException     when a file cannot be read
     */
    public static List<String> unpinned(List<Path> files) {
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(files, "the list of files")) {
            String name = String.valueOf(file.getFileName());
            if (name.startsWith("Dockerfile") || name.startsWith("Containerfile") || name.endsWith(".dockerfile")) {
                dockerfile(file, problems);
            } else if (name.endsWith(".yml") || name.endsWith(".yaml")) {
                yaml(file, problems);
            } else {
                throw new IllegalArgumentException("neither a Dockerfile nor a YAML file: " + file);
            }
        }
        return problems;
    }

    private static void dockerfile(Path file, List<String> problems) {
        String text = read(file);
        Set<String> stages = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        STAGE.matcher(text).results().forEach(stage -> stages.add(stage.group(1)));
        Matcher named = DOCKERFILE_IMAGE.matcher(text);
        while (named.find()) {
            String image = named.group("image");
            if (!image.startsWith("$") && !"scratch".equals(image) && !stages.contains(image)
                    && !PINNED.matcher(image).matches()) {
                problems.add(file + ":" + SourceFiles.lineOf(text, named.start("image")) + ": " + image);
            }
        }
    }

    private static void yaml(Path file, List<String> problems) {
        String text = COMMENT_LINE.matcher(read(file)).replaceAll("");
        Matcher named = YAML_IMAGE.matcher(text);
        while (named.find()) {
            String image = named.group("image").replaceAll("^[\"']|[\"']$", "");
            Matcher variable = VARIABLE_WITH_DEFAULT.matcher(image);
            if (!REQUIRED_VARIABLE.matcher(image).matches()
                    && !PINNED.matcher(variable.matches() ? variable.group("image") : image).matches()) {
                problems.add(file + ":" + SourceFiles.lineOf(text, named.start("image")) + ": " + image);
            }
        }
        IMAGE_WITHOUT_VALUE.matcher(text).results().forEach(key -> problems
                .add(file + ":" + SourceFiles.lineOf(text, key.start("key")) + ": image: has no value on its line"));
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
