// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/**
 * Whether a path is a folder that is not a link, answered the same way on every operating system. A symbolic link is reported by the JDK as a link, but a Windows junction (or any
 * other reparse point) is reported as a folder that is also {@code other}, and {@link Files#isDirectory} without following links says {@code true} for it. A caller that means "a
 * real folder, not a link" therefore asks here and not with {@code Files.isDirectory(path, NOFOLLOW_LINKS)}, which only means "a folder, as far as the JDK can tell without following".
 */
public final class PlainFolders {

    private PlainFolders() {
    }

    /**
     * Returns whether the attributes read of a path without following links ({@code NOFOLLOW_LINKS}) are those of a folder that is not a link of either kind.
     *
     * @param attributes the file attributes read with {@link LinkOption#NOFOLLOW_LINKS}
     * @return {@code true} when {@code attributes} describe a real directory and neither a symbolic link nor an {@code other} reparse point
     */
    public static boolean isPlainFolder(BasicFileAttributes attributes) {
        Objects.requireNonNull(attributes, "attributes");
        return attributes.isDirectory() && !attributes.isSymbolicLink() && !attributes.isOther();
    }

    /**
     * Returns whether the path is a folder that is not a link (a symbolic link, a junction or another reparse point), the last name of the path not followed. {@code false} for a path
     * that is not there or cannot be read, as {@link Files#isDirectory} answers.
     *
     * @param path the path to inspect
     * @return {@code true} when {@code path} is a plain directory, {@code false} otherwise
     */
    public static boolean isPlainFolder(Path path) {
        Objects.requireNonNull(path, "path");
        try {
            return isPlainFolder(Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS));
        } catch (IOException | SecurityException unreadable) {
            log().log(System.Logger.Level.DEBUG, "Cannot read the attributes of a path ({0})", unreadable.getClass().getSimpleName());
            return false;
        }
    }

    private static System.Logger log() {
        return System.getLogger(PlainFolders.class.getName());
    }
}
