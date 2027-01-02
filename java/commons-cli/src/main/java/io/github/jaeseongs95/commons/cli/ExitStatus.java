// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The process exit codes of every command. */
@RequiredArgsConstructor
public enum ExitStatus {

    /** The command did its work. */
    SUCCESS(0),
    /** The work was refused or failed. */
    FAILURE(1),
    /** The command line is wrong. */
    USAGE(2),
    /** The command stopped because a step that only the operator can do is missing; a rerun continues where it stopped. */
    OPERATOR_STEP(3);

    /** The exit code. */
    @Getter
    private final int code;
}
