// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Rules of shell and batch scripts, read as text. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ScriptRules {

    private static final Pattern COMMENT = Pattern.compile("\\s*(?:#|::|@?rem(?:\\s|$))", Pattern.CASE_INSENSITIVE);

    /**
     * The lines of a script that are not comments, however a batch file or a shell script writes them, so that a check that only
     * a comment names is not taken for one that is made.
     *
     * @param script the text of the script
     * @return the other lines, joined by newlines
     */
    public static String withoutComments(String script) {
        return script.lines().filter(line -> !COMMENT.matcher(line).lookingAt()).collect(Collectors.joining("\n"));
    }

    /**
     * The text of a function of a script, from the line of its name to its end: {@code name() {} up to {@code }} at the start of
     * a line in a shell script, and {@code :name} up to the next label in a batch file.
     *
     * @param script the script file, a batch file when its name ends with {@code .cmd} or {@code .bat}
     * @param name   the name of the function
     * @return the text, empty when the script has no such function
     * @throws java.io.UncheckedIOException when the file cannot be read
     */
    public static String function(Path script, String name) {
        String file = script.toString();
        boolean batch = file.endsWith(".cmd") || file.endsWith(".bat");
        String opening = batch ? ":" + Pattern.quote(name) : Pattern.quote(name) + "\\(\\) \\{";
        String end = batch ? "(?=^:|\\z)" : "^}$";
        String text = SourceFiles.read(script).replace("\r\n", "\n");
        return Pattern.compile("(?ms)^" + opening + "$.*?" + end).matcher(text).results().map(MatchResult::group)
                .collect(Collectors.joining()).strip();
    }

    /**
     * The functions that several scripts carry and that do not have the same text in each, so that what the tests of one script
     * show holds for all.
     *
     * @param functions the names of the functions
     * @param scripts   the scripts that carry them, at least two
     * @param normalize removes what names the script itself, such as its file name, from the text of a function
     * @return one text per function that a script does not have or that differs
     * @throws IllegalArgumentException     when there is no function or fewer than two scripts
     * @throws java.io.UncheckedIOException when a script cannot be read
     */
    public static List<String> differingFunctions(Collection<String> functions, List<Path> scripts, UnaryOperator<String> normalize) {
        if (functions.isEmpty() || scripts.size() < 2) {
            throw new IllegalArgumentException("a function and two scripts are needed to compare");
        }
        List<String> problems = new ArrayList<>();
        for (String name : functions) {
            Map<Path, String> texts = new LinkedHashMap<>();
            scripts.forEach(script -> texts.put(script, normalize.apply(function(script, name))));
            texts.forEach((script, text) -> {
                if (text.isEmpty()) {
                    problems.add(script + ": has no function " + name);
                }
            });
            if (texts.values().stream().filter(text -> !text.isEmpty()).distinct().count() > 1) {
                problems.add(name + ": differs between " + scripts);
            }
        }
        return problems;
    }

    /**
     * As {@link #differingLines(Path, Path, Pattern, UnaryOperator)} for scripts whose lines name nothing of their own.
     *
     * @param first  one script
     * @param second the other
     * @param lines  the pattern of the lines
     * @return one text per problem
     * @throws java.io.UncheckedIOException when a script cannot be read
     */
    public static List<String> differingLines(Path first, Path second, Pattern lines) {
        return differingLines(first, second, lines, UnaryOperator.identity());
    }

    /**
     * Lines that two scripts carry without a name, unlike a {@linkplain #function function}, and that do not have the same text in
     * both. From each script the lines that the pattern matches are taken in their order. The pattern is read over the whole text,
     * with {@code ^} and {@code $} at each line, so a match may cover several lines, all of which are taken. A script without such
     * a line is a problem too: nothing was compared for it.
     *
     * @param first     one script
     * @param second    the other
     * @param lines     the pattern of the lines
     * @param normalize removes what names the script itself, such as the prefix of its variables, from the lines joined by newlines
     * @return one text per problem: a script without a line, or both texts where they differ
     * @throws java.io.UncheckedIOException when a script cannot be read
     */
    public static List<String> differingLines(Path first, Path second, Pattern lines, UnaryOperator<String> normalize) {
        Pattern multiline = Pattern.compile(lines.pattern(), lines.flags() | Pattern.MULTILINE);
        List<String> one = matchingLines(first, multiline);
        List<String> two = matchingLines(second, multiline);
        List<String> problems = new ArrayList<>();
        if (one.isEmpty()) {
            problems.add(first + ": has no line that matches " + lines.pattern());
        }
        if (two.isEmpty()) {
            problems.add(second + ": has no line that matches " + lines.pattern());
        }
        if (problems.isEmpty()) {
            String left = normalize.apply(String.join("\n", one));
            String right = normalize.apply(String.join("\n", two));
            if (!left.equals(right)) {
                problems.add(first + " and " + second + ": the lines differ:\n" + left + "\nand:\n" + right);
            }
        }
        return problems;
    }

    private static List<String> matchingLines(Path script, Pattern pattern) {
        String text = SourceFiles.read(script).replace("\r\n", "\n");
        BitSet matched = new BitSet();
        pattern.matcher(text).results().forEach(match -> matched.set((int) SourceFiles.lineOf(text, match.start()) - 1,
                (int) SourceFiles.lineOf(text, Math.max(match.start(), match.end() - 1))));
        List<String> all = text.lines().toList();
        return matched.stream().filter(line -> line < all.size()).mapToObj(all::get).toList();
    }
}
