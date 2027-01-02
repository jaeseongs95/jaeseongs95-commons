// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;

/** Runs a command to its end: {@code ToolProcess::run}. Code that runs tools takes one, so that its tests can put their own answers in its place. */
@FunctionalInterface
public interface ToolRunner {
    /**
     * Runs the command, as {@link ToolProcess#run(ToolProcess.Command)} does.
     *
     * @param command what to run
     * @return how the run ended
     * @throws IOException when the tool cannot be run or its output cannot be read
     * @throws InterruptedException when the calling thread is interrupted
     */
    ToolProcess.Result run(ToolProcess.Command command) throws IOException, InterruptedException;
}
