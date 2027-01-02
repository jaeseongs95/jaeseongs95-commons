// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import java.time.Duration;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/** The interval of the keep-alive pings of a server. */
public final class KeepAlive {

    private KeepAlive() {
    }

    /**
     * The effective interval: the override when there is one, else the configured one, where zero turns the pings off.
     *
     * @param override an interval that takes the place of the configured one, or {@code null}
     * @param configured the configured interval, zero or positive
     * @param idle the idle timeout of the sessions
     * @return the interval, or {@code null} for no pings
     * @throws IllegalArgumentException when the override is not positive, or the idle timeout is not longer than the interval
     */
    public static @Nullable Duration resolve(@Nullable Duration override, Duration configured, Duration idle) {
        Objects.requireNonNull(configured, "configured");
        Objects.requireNonNull(idle, "idle");
        Duration keepAlive;
        if (override != null) {
            if (!override.isPositive()) {
                throw new IllegalArgumentException("the keep-alive override must be positive");
            }
            keepAlive = override;
        } else {
            keepAlive = configured.isZero() ? null : configured;
        }
        if (keepAlive != null && idle.compareTo(keepAlive) <= 0) {
            throw new IllegalArgumentException("the session idle timeout must be greater than the effective keep-alive interval");
        }
        return keepAlive;
    }
}
