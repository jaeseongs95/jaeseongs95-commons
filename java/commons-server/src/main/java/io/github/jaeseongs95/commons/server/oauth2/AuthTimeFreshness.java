// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Whether the {@code auth_time} of an ID token proves a new authentication for a re-authentication that was asked for with {@code max_age=0} (OpenID Connect Core, section 3.1.2.1).
 */
public final class AuthTimeFreshness {
    private AuthTimeFreshness() {
    }

    /**
     * Judges an {@code auth_time}. It must be present, not later than {@code now} plus the skew and not older than {@code maxAge}. Without an {@code auth_time} of the sign-in that is
     * re-authenticated it must not be before the second the re-authentication started in, so a token of before the request is refused. With one it must be after that one, and not before the start
     * minus the skew.
     *
     * @param authTime the {@code auth_time} of the answer, or null when it has none
     * @param startedAt when the re-authentication started
     * @param prior the {@code auth_time} of the sign-in being re-authenticated, or null when it has none
     * @param now the time of the answer
     * @param skew the clock error allowed between the application and the provider; not negative
     * @param maxAge the oldest {@code auth_time} accepted; positive
     * @return {@code true} if the authentication is new
     * @throws IllegalArgumentException when {@code skew} is negative or {@code maxAge} is not positive
     * @throws NullPointerException when {@code startedAt}, {@code now}, {@code skew} or {@code maxAge} is null
     */
    public static boolean isFresh(@Nullable Instant authTime, Instant startedAt, @Nullable Instant prior, Instant now, Duration skew, Duration maxAge) {
        Objects.requireNonNull(startedAt, "startedAt");
        Objects.requireNonNull(now, "now");
        if (skew.isNegative()) {
            throw new IllegalArgumentException("skew must not be negative: " + skew);
        }
        if (maxAge.isZero() || maxAge.isNegative()) {
            throw new IllegalArgumentException("maxAge must be positive: " + maxAge);
        }
        if (authTime == null || authTime.isAfter(now.plus(skew)) || authTime.isBefore(now.minus(maxAge))) {
            return false;
        }
        if (prior == null) {
            return !authTime.isBefore(startedAt.truncatedTo(ChronoUnit.SECONDS));
        }
        return !authTime.isBefore(startedAt.minus(skew)) && authTime.isAfter(prior);
    }
}
