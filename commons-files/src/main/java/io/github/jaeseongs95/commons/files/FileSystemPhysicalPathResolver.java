// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Default {@link PhysicalPathResolver}: the place a path lands as {@link KernelPaths#physical(Path)} reads it, (a {@code ..} after a link
 * climbs from where the link leads, on every operating system; a link whose target is missing is followed to it), in the case-folded spelling ({@link CaseSensitivity#folded}) where
 * the file system takes two cases for one ({@link CaseSensitivity}). A place that reading cannot name (an unreadable ancestor, a junction whose target is missing, a chain of
 * links too long) fails closed with {@link PhysicalPathResolutionException}; a case rule the probe cannot tell is taken as folding case, so two paths that differ by case only are
 * then the same key.
 *
 * <p>Two hard links of one file are two keys: a key is made from the names that lead to a place, and a hard link is another name for the file, not a way to it. The judgment is
 * of the paths an action declares to write, which are names.
 */
public final class FileSystemPhysicalPathResolver implements PhysicalPathResolver {
    private final CaseSensitivity caseSensitivity;

    /**
     * Creates a resolver backed by {@link KernelPaths} and the given case-sensitivity probe.
     *
     * @param caseSensitivity the probe that says whether two cases are one name where a path lands
     */
    public FileSystemPhysicalPathResolver(CaseSensitivity caseSensitivity) {
        this.caseSensitivity = Objects.requireNonNull(caseSensitivity, "caseSensitivity");
    }

    @Override
    public String resolveCanonicalKey(@Nullable Path absolutePath) {
        if (absolutePath == null || !absolutePath.isAbsolute()) {
            throw new PhysicalPathResolutionException("Path must be absolute: " + absolutePath);
        }
        if (absolutePath.getRoot() != null && !Files.exists(absolutePath.getRoot())) {
            throw new PhysicalPathResolutionException("Filesystem root does not exist for path: " + absolutePath);
        }
        Path physical = KernelPaths.physical(absolutePath);
        if (KernelPaths.climbs(physical)) {
            throw new PhysicalPathResolutionException("Cannot resolve the physical place of: " + absolutePath);
        }
        String key = slashed(physical);
        return caseSensitivity.distinguishesCase(physical) ? key : CaseSensitivity.folded(key);
    }

    /**
     * The path as {@code /} text, the form the keys are made in. See {@link PathText#slashed(Path)}.
     */
    static String slashed(Path path) {
        return PathText.slashed(path);
    }
}
