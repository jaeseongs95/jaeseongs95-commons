// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Rules of GitHub workflow files, read as text. Each returns its findings as {@code file:line: what}. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class WorkflowRules {

    /** A {@code uses:} line; the group is the rest of the line after the blanks behind {@code uses:}. */
    private static final Pattern USES = Pattern.compile("^[ \\t]*(?:-[ \\t]+)?uses:[ \\t]*+(.*+)$");
    /** An external action: owner/repository with an optional path, a full commit in lower case hex, the version as a comment. */
    private static final Pattern PINNED = Pattern.compile(
            "([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)(?:/[A-Za-z0-9_./-]+)?@([0-9a-f]{40}) # v\\d+\\.\\d+\\.\\d+");
    /** A call of pip that installs, as a module, as a program or in a virtual environment. */
    private static final Pattern PIP_INSTALL =
            Pattern.compile("(?:^|[\\s\"&|;(/\\\\])pip3?(?:\\.exe)?\"?[ \\t]+(?:-\\S+[ \\t]+)*install\\b");
    private static final Pattern DASH = Pattern.compile("^([ \\t]*)-[ \\t]");

    /**
     * The external actions that are not pinned to a full commit with the version as a comment, so that a moved or stolen tag
     * cannot change what runs. A local workflow or action ({@code ./}) is not external.
     *
     * @param workflows the workflow files, at least one
     * @return one text per action
     * @throws IllegalArgumentException     when no file is given
     * @throws java.io.UncheckedIOException when a file cannot be read
     */
    public static List<String> unpinnedActions(List<Path> workflows) {
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(workflows, "the list of workflows")) {
            List<String> lines = lines(file);
            for (int at = 0; at < lines.size(); at++) {
                Matcher uses = USES.matcher(lines.get(at));
                if (!uses.matches()) {
                    continue;
                }
                String value = uses.group(1).stripTrailing();
                if (!value.startsWith("./") && !PINNED.matcher(value).matches()) {
                    problems.add(file + ":" + (at + 1) + ": " + value);
                }
            }
        }
        return problems;
    }

    /**
     * The files in which not every checkout turns the credential persistence off ({@code persist-credentials: false}), so that a
     * later step of the job could use the token of the checkout.
     *
     * @param workflows the workflow files, at least one
     * @return one text per file
     * @throws IllegalArgumentException     when no file is given
     * @throws java.io.UncheckedIOException when a file cannot be read
     */
    public static List<String> persistedCredentials(List<Path> workflows) {
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(workflows, "the list of workflows")) {
            List<String> lines = lines(file);
            long checkouts = lines.stream().filter(line -> !isComment(line) && line.contains("uses: actions/checkout@")).count();
            long disabled = lines.stream().filter(line -> "persist-credentials: false".equals(line.strip())).count();
            if (checkouts != disabled) {
                problems.add(file + ": " + checkouts + " checkouts and " + disabled + " with persist-credentials: false");
            }
        }
        return problems;
    }

    /**
     * The installs of pip that do not require the hashes of what they install. A command that goes on with {@code \} is read as
     * one.
     *
     * @param workflows the workflow files, at least one
     * @return one text per install
     * @throws IllegalArgumentException     when no file is given
     * @throws java.io.UncheckedIOException when a file cannot be read
     */
    public static List<String> unhashedInstalls(List<Path> workflows) {
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(workflows, "the list of workflows")) {
            List<String> lines = lines(file);
            for (int at = 0; at < lines.size(); at++) {
                if (isComment(lines.get(at))) {
                    continue;
                }
                int first = at;
                StringBuilder command = new StringBuilder(lines.get(at).stripTrailing());
                while (command.length() > 0 && command.charAt(command.length() - 1) == '\\' && at + 1 < lines.size()) {
                    command.setLength(command.length() - 1);
                    command.append(' ').append(lines.get(++at).strip());
                }
                String text = command.toString();
                if (PIP_INSTALL.matcher(text).find() && !text.contains("--require-hashes")) {
                    problems.add(file + ":" + (first + 1) + ": " + text.strip());
                }
            }
        }
        return problems;
    }

    /**
     * The uploads of artifacts without {@code overwrite: true}: a job that failed cannot be run again when what an earlier
     * attempt left is in the way.
     *
     * @param workflows the workflow files, at least one
     * @return one text per upload
     * @throws IllegalArgumentException     when no file is given
     * @throws java.io.UncheckedIOException when a file cannot be read
     */
    public static List<String> uploadsWithoutOverwrite(List<Path> workflows) {
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(workflows, "the list of workflows")) {
            List<String> lines = lines(file);
            for (int at = 0; at < lines.size(); at++) {
                if (!isComment(lines.get(at)) && lines.get(at).contains("uses: actions/upload-artifact@")
                        && step(lines, at).stream().noneMatch(line -> line.strip().matches("overwrite:[ \\t]*true(?:[ \\t]+#.*)?"))) {
                    problems.add(file + ":" + (at + 1) + ": upload without overwrite: true");
                }
            }
        }
        return problems;
    }

    /** The lines of the step that holds the line: from its dash to the next line that is not indented more than the dash. */
    private static List<String> step(List<String> lines, int at) {
        int start = at;
        while (start > 0 && !DASH.matcher(lines.get(start)).find()) {
            start--;
        }
        int indent = indent(lines.get(start));
        int end = start + 1;
        while (end < lines.size() && (lines.get(end).isBlank() || indent(lines.get(end)) > indent)) {
            end++;
        }
        return lines.subList(start, end);
    }

    static int indent(String line) {
        int at = 0;
        while (at < line.length() && (line.charAt(at) == ' ' || line.charAt(at) == '\t')) {
            at++;
        }
        return at;
    }

    static boolean isComment(String line) {
        return line.stripLeading().startsWith("#");
    }

    static List<String> lines(Path file) {
        return SourceFiles.read(file).lines().toList();
    }
}
