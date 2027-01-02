// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.io.Serial;

/** A list of field paths that {@link FieldSelection#parse} refused. The application turns the reason into its own error. */
public final class FieldSelectionException extends IllegalArgumentException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Why the paths are refused. */
    public enum Reason {
        /** There is no path. */
        EMPTY,
        /** An element is not a text. */
        NOT_TEXT,
        /** A path is not names joined by dots, or names a member that the answer cannot have. */
        UNKNOWN
    }

    /** The reason. */
    private final Reason reason;
    /** The refused path. */
    private final String path;

    FieldSelectionException(Reason reason, String path) {
        super("field paths are refused: " + reason);
        this.reason = reason;
        this.path = path;
    }

    /**
     * Why the paths are refused.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }

    /**
     * The refused path, whole.
     *
     * @return the path for {@link Reason#UNKNOWN}, otherwise the empty text
     */
    public String path() {
        return path;
    }
}
