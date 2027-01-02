// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Rules of source text that bytecode cannot express. Each returns the problems found, each with its file and line. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SourceRules {

    private static final List<String> OS_TOKENS = List.of("os.name", "os.arch", "separatorChar", "File.separator",
            "EnabledOnOs", "DisabledOnOs", "EnabledIf(\"os", "condition.OS", "SystemUtils.IS_OS", "/proc/");
    private static final Pattern OS_HELPER_CALL = Pattern
            .compile("\\b(?:isWindows|isLinux|isMac|isMacOs|isPosix|isUnix|windowsPaths)\\s*\\(");
    private static final Pattern PATH_SEPARATOR_SNIFF = Pattern.compile(
            "pathSeparator(?:Char)?\\s*(?:==|!=|\\.equals)|[\"';:]\\s*(?:==|!=|\\.equals\\s*\\()\\s*(?:java\\.io\\.)?File\\.pathSeparator");

    private static final String GRADLE_ASKS = "\\bOperatingSystem\\.current\\b|\\bOs\\.isFamily\\b";
    /** What a shell asks, in a script or in the text that a program hands to one; PowerShell names have no case. */
    private static final String SHELL_ASKS = "\\buname\\b|\\$\\{?OSTYPE\\b|(?i:\\$Is(?:Windows|Linux|MacOS)|\\$env:OS)\\b"
            + "|\\bOSVersion\\b|\\bIsOSPlatform\\b";
    private static final Pattern BUILD_AND_SHELL_OS = Pattern.compile(GRADLE_ASKS + "|" + SHELL_ASKS);
    private static final Pattern SCRIPT_OS = Pattern.compile("\\b(?:os\\.name|sys\\.platform|process\\.platform)\\b"
            + "|\\b(?:os\\.platform|os\\.type|platform\\.system|platform\\.platform)\\s*\\(|" + GRADLE_ASKS + "|" + SHELL_ASKS);
    private static final List<String> SCRIPTS = List.of(".js", ".mjs", ".ts", ".py", ".sh", ".ps1");
    private static final List<String> JVM_SOURCES = List.of(".java", ".gradle", ".gradle.kts");
    /** Folders that hold what the tools of a script install or cache, and no source of the build. */
    private static final Set<String> NOT_SOURCES = Set.of("node_modules", "__pycache__", ".pytest_cache");

    private static final Pattern INJECTION = Pattern.compile("@(?:.*\\.)?(?:Autowired|Inject)");

    private static final Pattern PLAIN_ENVIRONMENT_CHANGE =
            Pattern.compile("(?:.*\\.)?environment\\(\\)\\.(?:put|putAll|remove)");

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
     * the build scripts ({@code *.gradle}, {@code *.gradle.kts}): a program is found by looking for it in the folders of the PATH,
     * and neither {@code OperatingSystem.current} nor {@code Os.isFamily} is asked. A script ({@code *.js}, {@code *.mjs},
     * {@code *.ts}, {@code *.py}, {@code *.sh}, {@code *.ps1}) does not ask for the name of the platform either. No file of these
     * asks a shell for it: {@code uname}, {@code $OSTYPE}, {@code $IsWindows}, {@code $IsLinux}, {@code $IsMacOS},
     * {@code $env:OS}, {@code OSVersion}, {@code IsOSPlatform}. The folders {@code node_modules}, {@code __pycache__} and
     * {@code .pytest_cache} are not entered. The text is read as it stands, comments and literals included.
     *
     * @param roots folders or single files
     * @return one text per kind of detection in a file, at its first line
     * @throws IllegalArgumentException when the roots hold no such file
     * @throws java.io.UncheckedIOException when a root does not exist or cannot be read
     */
    public static List<String> operatingSystemDetection(Path... roots) {
        String[] endings = Stream.concat(JVM_SOURCES.stream(), SCRIPTS.stream()).toArray(String[]::new);
        List<Path> files = Stream.of(roots).flatMap(root -> SourceFiles.under(root, NOT_SOURCES, endings).stream()).toList();
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(files, Arrays.toString(roots))) {
            String text = SourceFiles.read(file);
            if (SCRIPTS.stream().anyMatch(file.toString()::endsWith)) {
                Matcher script = SCRIPT_OS.matcher(text);
                if (script.find()) {
                    problems.add(place(file, text, script.start()) + "operating system detection '" + script.group().strip() + "'");
                }
                continue;
            }
            for (String token : OS_TOKENS) {
                int at = text.indexOf(token);
                if (at >= 0) {
                    problems.add(place(file, text, at) + "operating system detection '" + token + "'");
                }
            }
            Matcher asked = BUILD_AND_SHELL_OS.matcher(text);
            if (asked.find()) {
                problems.add(place(file, text, asked.start()) + "operating system detection '" + asked.group() + "'");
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
        CodeUses.in(SourceFiles.requiredJavaUnder(roots), INJECTION)
                .forEach((file, uses) -> uses.forEach(use -> problems.add(file + ":" + use)));
        return problems;
    }

    /**
     * No file holds a text that the pattern matches, such as a switch of the build that opens a package of the JDK or the name of
     * a vendor. The text is read as it stands, comments and literals included. A file that may hold it is left out of the list by
     * the caller.
     *
     * @param files     the files to read, at least one
     * @param forbidden the pattern of what no file may hold, not empty
     * @return one text per line and matched text, which begins with the file and the line
     * @throws IllegalArgumentException when no file is given or the pattern is empty
     * @throws java.io.UncheckedIOException when a file does not exist or cannot be read
     */
    public static List<String> forbiddenText(List<Path> files, Pattern forbidden) {
        if (forbidden.pattern().isEmpty()) {
            throw new IllegalArgumentException("no text to look for");
        }
        List<String> problems = new ArrayList<>();
        for (Path file : SourceFiles.required(files, "the list of files")) {
            String text = SourceFiles.read(file);
            Set<String> found = new HashSet<>();
            Matcher matcher = forbidden.matcher(text);
            while (matcher.find()) {
                String problem = place(file, text, matcher.start()) + "contains " + matcher.group();
                if (found.add(problem)) {
                    problems.add(problem);
                }
            }
        }
        return problems;
    }

    /**
     * No source changes the variables of a child process through the plain map of {@link ProcessBuilder#environment()}: where
     * the names of variables have no case, a plain {@code put} adds a second variable beside an inherited one of another case and
     * a plain {@code remove} leaves it. A {@code put}, {@code putAll} or {@code remove} straight on the map, called or handed on
     * as a method reference, is found. A file that has to change the map itself is filtered from the answer by the caller.
     *
     * @param roots folders or single files
     * @return one text per change, with its file and line
     * @throws IllegalArgumentException when the roots hold no Java file or a file cannot be parsed
     */
    public static List<String> directEnvironmentChanges(Path... roots) {
        List<String> problems = new ArrayList<>();
        CodeUses.in(SourceFiles.requiredJavaUnder(roots), PLAIN_ENVIRONMENT_CHANGE)
                .forEach((file, uses) -> uses.forEach(use -> problems.add(file + ":" + use)));
        return problems;
    }

    /**
     * The package folders under the source roots that hold a Java file and whose {@code package-info.java} is missing or does not
     * carry the annotation in code; an annotation that only a comment names does not count.
     *
     * @param annotation  the fully qualified name of the annotation, such as {@code org.jspecify.annotations.NullMarked}
     * @param sourceRoots the folders of the sources, such as {@code src/main/java}
     * @return the folders without it, sorted
     * @throws IllegalArgumentException when the name has no package, the roots hold no Java file or a file cannot be parsed
     */
    public static List<String> packagesWithoutAnnotation(String annotation, Path... sourceRoots) {
        int dot = annotation.lastIndexOf('.');
        if (dot < 1 || dot == annotation.length() - 1) {
            throw new IllegalArgumentException("no fully qualified name: " + annotation);
        }
        Pattern written = Pattern.compile("@(?:" + Pattern.quote(annotation.substring(0, dot + 1)) + ")?"
                + Pattern.quote(annotation.substring(dot + 1)));
        Set<Path> packages = new TreeSet<>();
        for (Path file : SourceFiles.requiredJavaUnder(sourceRoots)) {
            Path folder = file.getParent();
            packages.add(folder == null ? Path.of("") : folder);
        }
        List<Path> infos = packages.stream().map(folder -> folder.resolve("package-info.java")).filter(Files::isRegularFile).toList();
        Set<Path> marked = infos.isEmpty() ? Set.of() : CodeUses.in(infos, written).keySet();
        return packages.stream().filter(folder -> !marked.contains(folder.resolve("package-info.java"))).map(Path::toString)
                .toList();
    }

    private static String place(Path file, String text, int at) {
        return file + ":" + SourceFiles.lineOf(text, at) + ": ";
    }
}
