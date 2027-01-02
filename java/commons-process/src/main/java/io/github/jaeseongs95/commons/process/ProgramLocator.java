// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.base.SafeFailure;
import org.jspecify.annotations.Nullable;

/**
 * Where the program of a run is looked for. The JDK looks for a relative program against the caller's own working directory (on Windows) or the child's
 * (elsewhere), neither of which need be the root the run is about. So a program named with a path that is not absolute is looked for from the root. A program named without
 * a path is left to the operating system's own search (the caller's {@code PATH}); the root is not searched for it.
 *
 * <p>"A path" is what {@link Path} reads as more than one name on this system: {@code ./gradlew} on every system, {@code .\gradlew.bat} only where the backslash separates
 * names. A program with a root of its own ({@code C:\tool.exe}, {@code \tool.exe}, {@code C:tool.exe}) is left as written.
 */
public class ProgramLocator {
    /** Creates a new program locator. */
    public ProgramLocator() {
    }

    /**
     * What is handed to the operating system for {@code program}: the program from the root when it is a relative path, as written otherwise.
     *
     * @param program the program name or path
     * @param root the root directory used to resolve relative paths
     * @return the resolved path string, or {@code program} unchanged if it is bare, rooted, or not a valid path
     * @throws NullPointerException when {@code program} or {@code root} is {@code null}
     */
    public String locate(String program, Path root) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(root, "root");
        Path path;
        try {
            path = Path.of(program);
        } catch (InvalidPathException notAPath) {
            log().log(System.Logger.Level.DEBUG, "The program is not a path on this system; it is left to the operating system as written", SafeFailure.capture(notAPath));
            return program;
        }
        if (path.getRoot() != null || path.getNameCount() < 2) {
            return program;
        }
        return root.resolve(path).normalize().toString();
    }

    /**
     * The program named {@code name} on the search path of {@code environment}: the first of {@link #allOnPath}.
     *
     * @param name the bare program name, without a folder
     * @param environment the variables whose {@code PATH} is searched (and whose {@code PATHEXT}, when it has one)
     * @return the absolute path of the program, or empty when no folder of the search path holds it
     * @throws NullPointerException when an argument is null
     * @throws IllegalArgumentException when {@code name} is empty or names a folder
     */
    public Optional<Path> onPath(String name, Map<String, String> environment) {
        return allOnPath(List.of(Objects.requireNonNull(name, "name")), environment).stream().findFirst();
    }

    /**
     * Every program of {@code names} on the search path of {@code environment}, folder by folder and within a folder in the order of the names: a program of an earlier folder
     * comes before another name's program of a later one. The operating system would search the path of this process, which may be another one. The variables {@code PATH} and
     * {@code PATHEXT} are found in the exact spelling first and then in any letter case. Where there is a {@code PATHEXT}, a name that ends in none of its endings is tried with each
     * of them, in lower case, in their order. Only absolute folders are searched; a folder entry that is no path is passed over. A folder or a link to one (a junction) is not a program,
     * and neither is a file the system would not run, nor a FIFO, a socket or a device; on a file system without POSIX attributes, a reparse point that only starting follows (an
     * app execution alias) is one.
     *
     * @param names the bare program names, without folders
     * @param environment the variables whose {@code PATH} is searched (and whose {@code PATHEXT}, when it has one)
     * @return the programs found, without repeats
     * @throws NullPointerException when an argument or a name is null
     * @throws IllegalArgumentException when a name is empty or names a folder
     */
    public List<Path> allOnPath(List<String> names, Map<String, String> environment) {
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(environment, "environment");
        for (String name : names) {
            if (name.isEmpty() || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) {
                throw new IllegalArgumentException("A program name holds no folder: " + name);
            }
        }
        List<String> endings = EnvironmentNames.find(environment, "PATHEXT", true).stream()
                .flatMap(variable -> Arrays.stream(variable.getValue().split(";")))
                .filter(ending -> !ending.isEmpty())
                .map(ending -> ending.toLowerCase(Locale.ROOT))
                .toList();
        String searched = EnvironmentNames.find(environment, "PATH", true).map(Map.Entry::getValue).orElse("");
        LinkedHashSet<Path> found = new LinkedHashSet<>();
        for (String entry : searched.split(File.pathSeparator)) {
            folder(entry).ifPresent(folder -> names.forEach(name -> candidates(name, endings).stream()
                    .map(folder::resolve).filter(ProgramLocator::isProgram).findFirst().ifPresent(found::add)));
        }
        return List.copyOf(found);
    }

    /**
     * The {@code java} program that runs this process: the command of the process where the system tells it, the launcher of {@code java.home} otherwise.
     *
     * @return the program, or empty when neither gives one
     */
    public static Optional<Path> currentJava() {
        return javaOf(ProcessHandle.current().info().command().orElse(null), Path.of(System.getProperty("java.home"), "bin"));
    }

    static Optional<Path> javaOf(@Nullable String command, Path launchers) {
        return Optional.ofNullable(command).map(Path::of)
                .or(() -> Stream.of("java", "java.exe").map(launchers::resolve).filter(Files::isRegularFile).findFirst());
    }

    private static List<String> candidates(String name, List<String> endings) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (endings.isEmpty() || endings.stream().anyMatch(lower::endsWith)) {
            return List.of(name);
        }
        List<String> candidates = new ArrayList<>(endings.size());
        endings.forEach(ending -> candidates.add(name + ending));
        return candidates;
    }

    private static Optional<Path> folder(String entry) {
        try {
            return Optional.of(Path.of(entry.replace("\"", ""))).filter(Path::isAbsolute);
        } catch (InvalidPathException noFolder) {
            log().log(System.Logger.Level.DEBUG, "An entry of the search path names no folder", SafeFailure.capture(noFolder));
            return Optional.empty();
        }
    }

    private static boolean isProgram(Path file) {
        if (Files.isRegularFile(file) && Files.isExecutable(file)) {
            return true;
        }
        try {
            // an app execution alias is a reparse point that only a start of the program follows
            // where there are POSIX attributes, "other" is a FIFO, a socket or a device; a junction is "other" and a directory
            BasicFileAttributes entry = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return entry.isOther() && !entry.isDirectory() && !file.getFileSystem().supportedFileAttributeViews().contains("posix");
        } catch (IOException absent) {
            log().log(System.Logger.Level.TRACE, "No program here ({0})", absent.getClass().getSimpleName());
            return false;
        }
    }

    private static System.Logger log() {
        return System.getLogger(ProgramLocator.class.getName());
    }
}
