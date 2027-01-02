// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Utf8Boundary;
import io.github.jaeseongs95.commons.process.ProcessTree;
import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.process.ToolRunner;

/**
 * How the tools that control services are run: by whom, found where, with which environment and within which time. Nothing they write is cut: it is kept whole.
 *
 * @param runner runs a command, {@code ToolProcess::run}
 * @param tools where the tools of the system are
 * @param environment what the environment of a tool is made of; a program that keeps code of its caller out removes those variables here
 *     ({@link ToolProcess.Environment#removingPrefixes})
 * @param directory the working folder of the tools, or {@code null} for the one of this program; the tools are named by their full path
 * @param query the longest a question about a state may take
 * @param manage the longest a command that registers, configures or removes may take
 * @param control the longest a command that starts or stops a service may take, which waits for the service
 * @param grace the time a tool that is ended is given to end by itself; zero to kill it at once
 * @param endWait how long the end of a killed tool and the rest of its output are waited for
 */
public record ServiceCommands(ToolRunner runner, SystemTools tools, ToolProcess.Environment environment, @Nullable Path directory, Duration query, Duration manage,
        Duration control, Duration grace, Duration endWait) {

    /**
     * Checks the parts.
     *
     * @throws NullPointerException when a part other than {@code directory} is {@code null}
     * @throws IllegalArgumentException when a limit or {@code endWait} is not positive or {@code grace} is negative
     */
    public ServiceCommands {
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(tools, "tools");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(grace, "grace");
        for (Duration limit : List.of(query, manage, control, endWait)) {
            if (limit.isNegative() || limit.isZero()) {
                throw new IllegalArgumentException("A time limit is positive: " + limit);
            }
        }
        if (grace.isNegative()) {
            throw new IllegalArgumentException("The grace is not negative: " + grace);
        }
    }

    ToolAnswer run(List<String> command, Duration limit) throws IOException, InterruptedException {
        ToolProcess.Capture whole = ToolProcess.Capture.bytes(Integer.MAX_VALUE, ToolProcess.Overflow.KEEP_HEAD);
        ToolProcess.Result result = runner.run(new ToolProcess.Command(command, directory, environment, ToolProcess.Stdin.none(), whole, whole, limit, grace, endWait,
                ToolProcess.Leftovers.END_ON_TIMEOUT));
        if (!result.survivors().isEmpty()) {
            System.getLogger(ServiceCommands.class.getName()).log(System.Logger.Level.WARNING, "Processes of an ended command are still running: {0}",
                    ProcessTree.describe(result.survivors()));
        }
        return new ToolAnswer(result.exitCode().orElse(-1), Utf8Boundary.decode(result.stdout().bytes()), Utf8Boundary.decode(result.stderr().bytes()), result.timedOut());
    }

    /** Runs a command that has to succeed; {@code step} names it in the failure. */
    void require(List<String> command, Duration limit, String step) throws IOException, InterruptedException {
        ToolAnswer answer = run(command, limit);
        if (!answer.succeeded()) {
            throw new ServiceCommandException(step, answer);
        }
    }
}
