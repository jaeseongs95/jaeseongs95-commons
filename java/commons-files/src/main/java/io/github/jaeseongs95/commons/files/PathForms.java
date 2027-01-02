// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.Path;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Forms of paths that can be written into a settings file, a unit file, an XML text or a command line as they are, without quoting or escaping.
 */
public final class PathForms {
    /**
     * One character of a plain name, as a regular expression: the letters, combining marks and digits of Unicode and {@code . _ + - ( )}. A space, a quote, what a file
     * or a shell reads as syntax, control and format characters and symbols are not among them. For a caller that writes the form of a whole path.
     */
    public static final String NAME_CHARACTER = "[\\p{L}\\p{M}\\p{N}._+()-]";

    private static final Pattern NAME = Pattern.compile(NAME_CHARACTER + "++");

    private PathForms() {
    }

    /**
     * Whether a path is absolute (the file system of the path says so, {@link Path#isAbsolute}), holds at least one name, and every name of it is made of
     * {@link #NAME_CHARACTER} alone and is neither {@code .} nor {@code ..}. How long a path may be is the file system's to say; a caller with a limit checks it.
     *
     * @param path the path
     * @return {@code true} for such a path
     */
    public static boolean isPlainAbsolute(Path path) {
        Objects.requireNonNull(path, "path");
        if (!path.isAbsolute() || path.getNameCount() == 0) {
            return false;
        }
        for (Path name : path) {
            String text = name.toString();
            if (".".equals(text) || "..".equals(text) || !NAME.matcher(text).matches()) {
                return false;
            }
        }
        return true;
    }
}
