// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import java.time.Duration;

/** How long a test waits for another thread before it takes it as stuck. */
final class Waits {

    static final Duration STUCK = Duration.ofSeconds(60);

    private Waits() {
    }
}
