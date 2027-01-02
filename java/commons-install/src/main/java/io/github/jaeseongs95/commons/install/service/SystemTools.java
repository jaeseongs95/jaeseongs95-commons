// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import io.github.jaeseongs95.commons.process.WindowsPrograms;

/**
 * The tools of the system, looked for in fixed folders only and never on the search path, which another account or folder could come first on. Links are followed on purpose:
 * distributions make these folders and tools links, and whoever can write them already decides what runs.
 *
 * <p>Where the host has a folder of Windows system tools, only that folder is looked into: a folder such as {@code /usr/bin} names a folder of the current drive there, which
 * any account may be able to make.
 *
 * @param linuxFolders the folders of a host without that folder, such as {@link #LINUX_FOLDERS}, looked into in this order; a program there has the right to be run
 * @param windowsSystemFolder the folder of the system tools of Windows ({@code System32}), empty on a host without Windows
 */
public record SystemTools(List<Path> linuxFolders, Optional<Path> windowsSystemFolder) {

    /** The folders of the system programs of a Linux distribution. */
    public static final List<Path> LINUX_FOLDERS = List.of(Path.of("/usr/bin"), Path.of("/bin"), Path.of("/usr/sbin"), Path.of("/sbin"));

    /**
     * Copies the folders.
     *
     * @throws NullPointerException when a part is {@code null}
     */
    public SystemTools {
        linuxFolders = List.copyOf(linuxFolders);
        Objects.requireNonNull(windowsSystemFolder, "windowsSystemFolder");
    }

    /**
     * The tools of this kind of host: {@link #LINUX_FOLDERS} and the {@code System32} below the {@code SystemRoot} of {@code environment}
     * ({@link WindowsPrograms#system32}).
     *
     * @param environment the variables, as {@link System#getenv()} gives them
     * @return the tools
     */
    public static SystemTools ofHost(Map<String, String> environment) {
        return new SystemTools(LINUX_FOLDERS, WindowsPrograms.system32(environment));
    }

    /**
     * The full path of a tool of the system.
     *
     * @param name the file name of the tool, such as {@code systemctl} or {@code sc.exe}
     * @return its path
     * @throws IOException when the system has no such tool
     * @throws IllegalArgumentException when the name is not a plain file name
     */
    public Path require(String name) throws IOException {
        if (name.isBlank() || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("A tool of the system is named by its file name");
        }
        if (windowsSystemFolder.isPresent()) {
            Path candidate = windowsSystemFolder.orElseThrow().resolve(name);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            throw new IOException("Required system tool not found: " + candidate);
        }
        for (Path folder : linuxFolders) {
            Path candidate = folder.resolve(name);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return candidate;
            }
        }
        throw new IOException("Required system tool not found: " + name);
    }
}
