// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import java.io.Serializable;

/** The reason of a refusal, whose text is {@link #messageKey()} in the message bundles. {@link CliError} has the reasons of the frame; a program has an enum of its own for the others. */
public interface ErrorKey extends Serializable {

    /**
     * The name of the reason, as an enum constant has it.
     *
     * @return the name
     */
    String name();

    /**
     * The key of its message.
     *
     * @return the key
     */
    String messageKey();
}
