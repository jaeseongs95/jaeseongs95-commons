// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Where a host keeps the settings of an installed program: {@code /etc/<name>} on a host with that layout, {@code C:/ProgramData/<name>/etc} on a Windows host. The layout is told by
 * what the host shows (the {@code ProgramData} variable, or a {@code C:/ProgramData} folder where there is no {@code /etc}), never by the name of the operating system.
 */
public final class HostLayout {

    private static final String WINDOWS_HOME_ROOT = "C:/ProgramData";
    private static final String WINDOWS_SETTINGS = "/etc";
    private static final String POSIX_SETTINGS_ROOT = "/etc";

    private HostLayout() {
    }

    /**
     * The two texts around the name of a program in the path of its settings folder.
     *
     * @param prefix what comes before the name
     * @param suffix what comes after the name
     */
    public record Settings(String prefix, String suffix) {
    }

    /**
     * The settings folder of this host.
     *
     * @param files the file system of the host
     * @param programData the value of the {@code ProgramData} variable, or {@code null} where the host has none
     * @return the texts around the name
     */
    public static Settings settings(FileSystem files, @Nullable String programData) {
        Objects.requireNonNull(files, "files");
        return settings(programData != null && !programData.isBlank() || hasWindowsRootOnly(files));
    }

    /**
     * The settings folder of a layout, for a program that writes the files of another host.
     *
     * @param windowsLayout whether the layout is the one of Windows
     * @return the texts around the name
     */
    public static Settings settings(boolean windowsLayout) {
        return windowsLayout ? new Settings(WINDOWS_HOME_ROOT + "/", WINDOWS_SETTINGS) : new Settings(POSIX_SETTINGS_ROOT + "/", "");
    }

    private static boolean hasWindowsRootOnly(FileSystem files) {
        Path windowsRoot = files.getPath(WINDOWS_HOME_ROOT);
        Path posixSettings = files.getPath(POSIX_SETTINGS_ROOT);
        return Files.isDirectory(windowsRoot) && !Files.isDirectory(posixSettings);
    }
}
