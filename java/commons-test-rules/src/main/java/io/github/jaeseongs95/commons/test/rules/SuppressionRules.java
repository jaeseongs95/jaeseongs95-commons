// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Nothing in a repository switches an analysis off: no suppressing annotation, no inline marker that tells a tool to look away,
 * no exclusion or ignore setting of the analysis, no compiler switch that turns a lint category off, and no call of a
 * restricted method of the JDK (which could only compile with a suppression or a switch). A finding is repaired at its cause.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SuppressionRules {

    /** Folders that hold no source: what builds, tools and package managers write. */
    private static final Set<String> SKIPPED = Set.of(".git", ".gradle", ".idea", ".kotlin", ".venv", "__pycache__", "build",
            "node_modules", "out");
    private static final Set<String> TEXT_EXTENSIONS = Set.of("java", "kt", "kts", "gradle", "properties", "yml", "yaml", "py",
            "js", "mjs", "cjs", "ts", "mts", "cts", "tsx", "css", "md", "html", "sh", "bash", "cmd", "bat", "ps1", "psm1", "sql",
            "xml", "toml", "json", "groovy", "env", "c", "h", "cc", "cpp", "hpp", "cs", "dockerfile", "svg", "txt", "jsx", "ini",
            "cfg", "conf", "config", "scss", "template", "example");
    /** Files that are known by their name or their folder: container builds and the Git hooks, which have no extension. */
    private static final Pattern NAMED_TEXT_FILE =
            Pattern.compile("(?:.*/)?(?:Dockerfile|Containerfile)(?:\\.[^/]+)?|\\.githooks/.+");
    /** A space in a marker stands for any number of blanks, none included, as the tools read them. */
    private static final Map<String, Pattern> MARKERS = markers(List.of("NOSONAR", "noinspection", "@SuppressFBWarnings",
            "CHECKSTYLE:OFF", "spotless:off", "# noqa", "# nosec", "# pylint: disable", "# type: ignore", "# pragma: no cover",
            "# pyright: ignore", "eslint-disable", "istanbul ignore", "c8 ignore", "v8 ignore", "@ts-ignore", "@ts-expect-error",
            "@ts-nocheck", "node:coverage", "// nolint", "#[allow", "#![allow", "NOLINT", "shellcheck disable", "hadolint ignore",
            "hadolint global ignore", "check=skip", "#pragma warning disable", "#pragma warning(disable",
            "#pragma GCC diagnostic ignored", "#pragma clang diagnostic ignored", "SuppressMessage", "yamllint disable",
            "zizmor: ignore", "stylelint-disable", "markdownlint-disable"));
    private static final List<String> ANALYSIS_SWITCHES = List.of("sonar.exclusions", "sonar.global.exclusions",
            "sonar.coverage.exclusions", "sonar.cpd.exclusions", "sonar.test.exclusions", "sonar.issue.ignore",
            "sonar.issue.enforce", "sonar.skip");
    private static final List<String> LINT_SWITCHES = List.of("-Xlint:-", "-Xlint:none", "-nowarn");
    /** Block comments, line comments and literals of Kotlin; its raw strings have no escapes. */
    private static final Pattern NOT_CODE_OF_KOTLIN = Pattern.compile(
            "\"\"\"[\\s\\S]*?\"\"\"|/\\*[\\s\\S]*?\\*/|//[^\\n]*|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])+'");
    private static final Pattern SUPPRESSING_ANNOTATION =
            Pattern.compile("@\\s*(?:[A-Za-z_$][\\w$]*\\s*\\.\\s*)*Suppress\\w*");
    private static final Pattern RESTRICTED_CALL = Pattern.compile("\\blibraryLookup\\s*\\(|\\.\\s*downcallHandle\\s*\\("
            + "|\\.\\s*upcallStub\\s*\\(|\\.\\s*reinterpret\\s*\\(|\\bSystem\\s*\\.\\s*load(?:Library)?\\s*\\("
            + "|\\bRuntime\\s*\\.\\s*getRuntime\\s*\\(\\s*\\)\\s*\\.\\s*load(?:Library)?\\s*\\(");
    /** A code span of a Markdown line: the document names what is in it, so no tool takes it as a marker. */
    private static final Pattern CODE_SPAN = Pattern.compile("`[^`\\n]+`");

    /**
     * Reads every text file under the root, but the ones in the folders that hold no source and the excluded ones, and returns
     * what switches an analysis off. The text files are those with a known ending, Dockerfiles and the Git hooks. Suppressing
     * annotations and restricted calls are looked for in the code of Java and Kotlin only, not in comments or literals; markers
     * anywhere but in the code spans of Markdown; analysis settings in every file but Markdown; lint switches in build scripts
     * and property files.
     *
     * @param root     the folder of the repository
     * @param excluded paths from the root with {@code /} of files that are not read, such as the samples of this rule
     * @return one text per finding as {@code path:line: what}
     * @throws IllegalArgumentException when no text file is found, or an excluded file does not exist
     * @throws UncheckedIOException     when a file cannot be read
     */
    public static List<String> problems(Path root, Set<String> excluded) {
        excluded.forEach(path -> {
            if (!Files.isRegularFile(root.resolve(path))) {
                throw new IllegalArgumentException("an excluded file does not exist: " + path);
            }
        });
        List<Path> files = SourceFiles.under(root, SKIPPED).stream()
                .filter(file -> !excluded.contains(relative(root, file)) && isText(relative(root, file))).toList();
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(files, root)) {
            check(relative(root, file), file, problems);
        }
        return problems;
    }

    private static void check(String path, Path file, List<String> problems) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        String text = read(file);
        if (name.endsWith(".java") || name.endsWith(".kt") || name.endsWith(".kts")) {
            String code = blanked(name.endsWith(".java") ? CodingScan.LEXEME : NOT_CODE_OF_KOTLIN, text);
            find(SUPPRESSING_ANNOTATION, code, path, problems);
            find(RESTRICTED_CALL, code, path, problems);
        }
        String acting = name.endsWith(".md") ? blanked(CODE_SPAN, text) : text;
        MARKERS.forEach((marker, pattern) -> {
            Matcher found = pattern.matcher(acting);
            if (found.find()) {
                problems.add(path + ":" + SourceFiles.lineOf(acting, found.start()) + ": " + marker);
            }
        });
        if (!name.endsWith(".md")) {
            contained(ANALYSIS_SWITCHES, text, path, problems);
        }
        if (name.endsWith(".kts") || name.endsWith(".gradle") || name.endsWith(".properties")) {
            contained(LINT_SWITCHES, text, path, problems);
        }
    }

    private static void find(Pattern pattern, String text, String path, List<String> problems) {
        Matcher found = pattern.matcher(text);
        while (found.find()) {
            problems.add(path + ":" + SourceFiles.lineOf(text, found.start()) + ": " + found.group().strip());
        }
    }

    private static void contained(List<String> wanted, String text, String path, List<String> problems) {
        for (String one : wanted) {
            int at = text.indexOf(one);
            if (at >= 0) {
                problems.add(path + ":" + SourceFiles.lineOf(text, at) + ": " + one);
            }
        }
    }

    private static boolean isText(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot >= 0 && TEXT_EXTENSIONS.contains(name.substring(dot + 1)) || NAMED_TEXT_FILE.matcher(path).matches();
    }

    /** The text with every match made blank, line breaks kept, so that a place keeps its line. */
    private static String blanked(Pattern notWanted, String text) {
        return notWanted.matcher(text).replaceAll(match -> Matcher.quoteReplacement(match.group().replaceAll("[^\\n]", " ")));
    }

    private static Map<String, Pattern> markers(List<String> names) {
        Map<String, Pattern> patterns = new LinkedHashMap<>();
        for (String name : names) {
            patterns.put(name, Pattern.compile(Arrays.stream(name.split(" ")).map(Pattern::quote)
                    .collect(Collectors.joining("[ \\t]*"))));
        }
        return patterns;
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(file + " cannot be read", e);
        }
    }
}
