// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * What one step of a flow of several steps leaves for the later ones. A later step that asks for a fact nobody made fails with the name of the step that makes it, instead of a null
 * pointer.
 *
 * @param <T> what the fact is
 */
public final class StepFact<T> {
    private final String step;
    private @Nullable T value;

    /**
     * A fact that is not made yet.
     *
     * @param step the name of the step that makes it
     */
    public StepFact(String step) {
        this.step = Objects.requireNonNull(step, "step");
    }

    /**
     * Keeps the fact.
     *
     * @param made the fact
     */
    public void set(T made) {
        value = Objects.requireNonNull(made, "made");
    }

    /**
     * The fact.
     *
     * @return what {@link #set} kept
     * @throws AssertionError if there is none
     */
    public T get() {
        T made = value;
        if (made == null) {
            throw new AssertionError("the fact of " + step + " is missing: that step did not run or failed");
        }
        return made;
    }

    /**
     * The fact, if it is there; from now on it is not.
     *
     * @return the fact, or empty
     */
    public Optional<T> take() {
        Optional<T> made = Optional.ofNullable(value);
        value = null;
        return made;
    }
}
