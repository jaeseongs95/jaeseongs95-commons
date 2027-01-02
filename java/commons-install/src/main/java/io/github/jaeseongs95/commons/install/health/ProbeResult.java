// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.health;

import java.util.Objects;

/**
 * The answer to one health question.
 *
 * @param up whether the service said it is up
 * @param detail {@code UP}, or why it is not taken for up
 */
public record ProbeResult(boolean up, String detail) {

    /**
     * Checks the parts.
     *
     * @throws NullPointerException when {@code detail} is {@code null}
     */
    public ProbeResult {
        Objects.requireNonNull(detail, "detail");
    }
}
