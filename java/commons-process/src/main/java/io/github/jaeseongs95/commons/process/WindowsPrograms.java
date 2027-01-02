// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.base.SafeFailure;
import io.github.jaeseongs95.commons.files.PathGuards;

/** Where Windows keeps the programs it brings, told by the environment rather than looked for on the search path, which another account or folder could come first on. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class WindowsPrograms {

    /**
     * The folder of the system tools of Windows ({@code System32}) below the {@code SystemRoot} that {@code environment} names, whatever the letter case of the name.
     *
     * @param environment the variables, as {@link System#getenv()} gives them
     * @return the folder, or empty where {@code SystemRoot} names no absolute folder that may be used, as on a host without Windows
     * @throws NullPointerException when {@code environment} is null
     */
    public static Optional<Path> system32(Map<String, String> environment) {
        Objects.requireNonNull(environment, "environment");
        return EnvironmentNames.find(environment, "SystemRoot", true).flatMap(variable -> {
            try {
                Path windows = PathGuards.userPath(variable.getValue());
                return windows.isAbsolute() ? Optional.of(windows.resolve("System32")) : Optional.empty();
            } catch (InvalidPathException refused) {
                System.getLogger(WindowsPrograms.class.getName()).log(System.Logger.Level.DEBUG, "SystemRoot names no usable folder", SafeFailure.capture(refused));
                return Optional.empty();
            }
        });
    }
}
