// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.Serial;

/**
 * Thrown when a path's physical location cannot be reliably resolved to compare two paths.
 * Callers comparing paths for potential overlap should treat this as fail-closed.
 */
public final class PhysicalPathResolutionException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception explaining why the physical path could not be resolved.
     *
     * @param message the detail message
     */
    public PhysicalPathResolutionException(String message) {
        super(message);
    }
}
