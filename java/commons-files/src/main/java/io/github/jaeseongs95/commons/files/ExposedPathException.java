// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

/** A path that is open to more than its policy allows and was not, or could not be, closed. */
public final class ExposedPathException extends IOException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** What is open; not kept through serialization, the message says it. */
    private final transient List<Exposure> exposures;

    /**
     * A refusal of {@code path}.
     *
     * @param path the refused path
     * @param exposures what is open
     */
    public ExposedPathException(Path path, List<Exposure> exposures) {
        super("Path refused: " + path + " has " + exposures.stream().map(Exposure::describe).collect(Collectors.joining(", ")));
        this.exposures = List.copyOf(exposures);
    }

    /**
     * Returns what is open.
     *
     * @return the exposures
     */
    public List<Exposure> exposures() {
        return exposures;
    }
}
