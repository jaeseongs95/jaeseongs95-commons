// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.Serial;
import java.util.Objects;

/** A text or a path that is not a {@link PortablePath}, with the reason as a value a caller can map to its own refusal. */
public final class PortablePathException extends IllegalArgumentException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Why the path was refused. */
    public enum Reason {
        /** The text is empty. */
        EMPTY,
        /** The text or path starts at a root of its own (a leading {@code /}, a drive, a share) instead of at the work folder. */
        ABSOLUTE,
        /** A part is {@code ..}, or a normalized path starts by leaving the work folder. */
        ESCAPES_ROOT,
        /** A part is {@code .} where only the whole text {@code .} (the work folder itself) may be. */
        DOT_PART,
        /** A part is empty (a doubled or trailing {@code /}). */
        EMPTY_PART,
        /** A single child name contains a path separator ({@code /} or {@code \}). */
        SEPARATOR_IN_NAME,
        /** A part holds the character NUL. */
        NUL_CHARACTER,
        /** The path is not under the folder it is made relative to. */
        OUTSIDE_ROOT,
        /** A part is not one name of the file system the path is made for. */
        NOT_A_NAME_OF_THIS_FILE_SYSTEM
    }

    private final transient Reason reason;

    PortablePathException(Reason reason, String message) {
        super(message);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * Returns the structured reason why the path was refused.
     *
     * @return the refusal {@link Reason}
     */
    public Reason reason() {
        return reason;
    }
}
