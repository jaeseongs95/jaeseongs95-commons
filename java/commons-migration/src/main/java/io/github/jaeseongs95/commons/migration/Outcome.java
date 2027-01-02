// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

/** What a history row says about its attempt. The column holds the constant's name; the runner is its only writer. */
public enum Outcome {
    /** The script ran to its end and its attempt was committed. */
    SUCCEEDED,
    /** The attempt failed, or is still running on a database whose DDL commits at once. */
    FAILED
}
