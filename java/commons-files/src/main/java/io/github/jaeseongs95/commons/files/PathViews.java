// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttributeView;

import org.jspecify.annotations.Nullable;

/** The attribute views of a path itself, never of what a link leads to. */
final class PathViews {
    private PathViews() {
    }

    /**
     * The view of {@code type} of {@code path}. It is {@code null} where the file system has no view of that type, as {@link Files#getFileAttributeView} says, although an analysis of the
     * JDK's code takes the call for one that always gives a view.
     */
    static <V extends FileAttributeView> @Nullable V noFollow(Path path, Class<V> type) {
        return Files.getFileAttributeView(path, type, LinkOption.NOFOLLOW_LINKS);
    }
}
