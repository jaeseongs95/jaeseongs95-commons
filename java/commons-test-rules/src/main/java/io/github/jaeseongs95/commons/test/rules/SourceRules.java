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

/** Rules of source text that bytecode cannot express. Each returns the problems found, each with its file and line. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SourceRules {

    private static final List<String> OS_TOKENS = List.of("os.name", "os.arch", "separatorChar", "File.separator",
            "EnabledOnOs", "DisabledOnOs", "EnabledIf(\"os", "condition.OS", "SystemUtils.IS_OS", "/proc/",
            "OperatingSystem.current(");
    private static final Pattern OS_HELPER_CALL = Pattern
            .compile("\\b(?:isWindows|isLinux|isMac|isMacOs|isPosix|isUnix|windowsPaths)\\s*\\(");
    private static final Pattern PATH_SEPARATOR_SNIFF = Pattern.compile(
            "pathSeparator(?:Char)?\\s*(?:==|!=|\\.equals)|[\"';:]\\s*(?:==|!=|\\.equals\\s*\\()\\s*(?:java\\.io\\.)?File\\.pathSeparator");

    private static final Pattern INJECTION = Pattern.compile("@(?:.*\\.)?(?:Autowired|Inject)");

    /**
     * The Java files under a folder, in the order of their paths.
     *
     * @param root the folder, or one file
     * @return the files, none when there is no Java file
     * @throws java.io.UncheckedIOException when the root does not exist or cannot be read
     */
    public static List<Path> javaFiles(Path root) {
        return SourceFiles.under(List.of(root), ".java");
    }

    /**
     * Java does not need to know the operating system. No source reads the OS name, decides by the path separator, switches a
     * test by operating system or reads {@code /proc}. Paths, {@code Files.isSameFile}, {@code PathMatcher},
     * {@code ProcessHandle} and file system capabilities ({@code supportedFileAttributeViews()}) replace them. The same holds for
     * the build scripts ({@code *.gradle.kts}): a program is found by looking for it in the folders of the PATH. The text is read
     * as it stands, comments and literals included.
     *
     * @param roots folders or single files
     * @return one text per kind of detection in a file, at its first line
     * @throws IllegalArgumentException when the roots hold no such file
     * @throws java.io.UncheckedIOException when a root does not exist or cannot be read
     */
    public static List<String> operatingSystemDetection(Path... roots) {
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.requiredUnder(roots, ".java", ".gradle.kts")) {
            String text = SourceFiles.read(file);
            for (String token : OS_TOKENS) {
                int at = text.indexOf(token);
                if (at >= 0) {
                    problems.add(place(file, text, at) + "operating system detection '" + token + "'");
                }
            }
            Matcher helper = OS_HELPER_CALL.matcher(text);
            if (helper.find()) {
                problems.add(place(file, text, helper.start()) + "OS-named helper '" + helper.group().strip() + "'");
            }
            Matcher separator = PATH_SEPARATOR_SNIFF.matcher(text);
            if (separator.find()) {
                problems.add(place(file, text, separator.start()) + "pathSeparator OS sniffing '" + separator.group().strip() + "'");
            }
        }
        return problems;
    }

    /**
     * No class is given its parts by {@code @Autowired} or {@code @Inject}, however the annotation is imported or written: a
     * class takes them through its one constructor. The words in a comment or a literal are no annotation.
     *
     * @param roots folders or single files
     * @return one text per annotation, with its file and line
     * @throws IllegalArgumentException when the roots hold no Java file or a file cannot be parsed
     */
    public static List<String> injectionAnnotations(Path... roots) {
        List<String> problems = new ArrayList<>();
        CodeUses.in(SourceFiles.requiredUnder(roots, ".java"), INJECTION)
                .forEach((file, uses) -> uses.forEach(use -> problems.add(file + ":" + use)));
        return problems;
    }

    /**
     * Build files carry none of the switches, such as one that opens a package of the JDK or turns preview features on.
     *
     * @param buildFiles the build files, at least one
     * @param switches   the texts that a build file must not contain, at least one
     * @return one text per switch in a file, at its first line
     * @throws IllegalArgumentException when no file or no switch is given
     * @throws java.io.UncheckedIOException when a file does not exist or cannot be read
     */
    public static List<String> forbiddenBuildSwitches(List<Path> buildFiles, List<String> switches) {
        if (switches.isEmpty()) {
            throw new IllegalArgumentException("no switch to look for");
        }
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(buildFiles, "the list of build files")) {
            String text = SourceFiles.read(file);
            for (String token : switches) {
                int at = text.indexOf(token);
                if (at >= 0) {
                    problems.add(place(file, text, at) + "contains " + token);
                }
            }
        }
        return problems;
    }

    private static String place(Path file, String text, int at) {
        return file + ":" + SourceFiles.lineOf(text, at) + ": ";
    }
}
