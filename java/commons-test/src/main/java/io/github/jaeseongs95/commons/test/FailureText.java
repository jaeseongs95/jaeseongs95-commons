// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

/** What a failure says: one line for the message of every cause, the whole text of each, so that a test can look for a part of it wherever in the chain it was said. */
public final class FailureText {
    private FailureText() {
    }

    /**
     * The messages of {@code failure} and its causes.
     *
     * @param failure what was thrown, or {@code null} when nothing was
     * @return one line per cause, outermost first; empty for {@code null}
     */
    public static String of(@Nullable Throwable failure) {
        return of(failure, _ -> Stream.empty());
    }

    /**
     * {@link #of(Throwable)} for causes that say more than their message: an exception that carries its findings beside it, such as a failed validation.
     *
     * @param failure what was thrown, or {@code null} when nothing was
     * @param details further lines of one cause, which follow its message
     * @return the lines; empty for {@code null}
     */
    public static String of(@Nullable Throwable failure, Function<? super Throwable, Stream<String>> details) {
        Objects.requireNonNull(details, "details");
        StringBuilder shown = new StringBuilder();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            shown.append(cause.getMessage()).append('\n');
            details.apply(cause).forEach(line -> shown.append(line).append('\n'));
        }
        return shown.toString();
    }
}
