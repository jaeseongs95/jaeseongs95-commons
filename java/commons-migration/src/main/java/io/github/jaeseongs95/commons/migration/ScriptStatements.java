// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

/** The statements of one attempt. */
public interface ScriptStatements {
    /** Runs the statements of the script. */
    void run();

    /**
     * Runs one statement of the caller's own, counted like a statement of the script: on a database whose DDL commits at once it is committed together with the count, and an
     * attempt that goes on after an earlier one passes it over when it was finished.
     *
     * @param statement the action that runs the statement
     */
    void unit(Runnable statement);
}
