// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

import io.github.jaeseongs95.commons.base.SafeFailure;

/**
 * Where the program of a run is looked for. The JDK looks for a relative program against the caller's own working directory (on Windows) or the child's
 * (elsewhere), neither of which need be the root the run is about. So a program named with a path that is not absolute is looked for from the root. A program named without
 * a path is left to the operating system's own search (the caller's {@code PATH}); the root is not searched for it.
 *
 * <p>"A path" is what {@link Path} reads as more than one name on this system: {@code ./gradlew} on every system, {@code .\gradlew.bat} only where the backslash separates
 * names. A program with a root of its own ({@code C:\tool.exe}, {@code \tool.exe}, {@code C:tool.exe}) is left as written.
 */
public class ProgramLocator {
    private static final System.Logger LOG = System.getLogger(ProgramLocator.class.getName());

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
            LOG.log(System.Logger.Level.DEBUG, "The program is not a path on this system; it is left to the operating system as written", SafeFailure.capture(notAPath));
            return program;
        }
        if (path.getRoot() != null || path.getNameCount() < 2) {
            return program;
        }
        return root.resolve(path).normalize().toString();
    }
}
