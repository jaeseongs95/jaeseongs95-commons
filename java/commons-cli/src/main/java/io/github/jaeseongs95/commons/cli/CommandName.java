// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.Serializable;

/** The name of a command of a program built on this module. A program has its own set, usually an enum that implements this. */
public interface CommandName extends Serializable {

    /**
     * The word on the command line.
     *
     * @return the word
     */
    String cliName();

    /**
     * The message key of the command line of this command in the usage text.
     *
     * @return the key
     */
    String usageKey();
}
