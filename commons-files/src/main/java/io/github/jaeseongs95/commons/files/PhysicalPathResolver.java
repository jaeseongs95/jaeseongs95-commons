// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.Path;

/**
 * Resolves an absolute path, as it was given, to a canonical physical path key so that
 * symbolic links, Windows junctions, and case-insensitive aliases referring to the same physical
 * location compare as overlapping. A {@code ..} is not removed as text before: after a link it climbs from where the link leads.
 */
@FunctionalInterface
public interface PhysicalPathResolver {
    /**
     * Resolves {@code absolutePath} to a forward-slash canonical physical key
     * (without trailing slash except for a root, and case-folded on case-insensitive filesystems).
     *
     * @throws PhysicalPathResolutionException when the physical location cannot be resolved
     */
    String resolveCanonicalKey(Path absolutePath);
}
