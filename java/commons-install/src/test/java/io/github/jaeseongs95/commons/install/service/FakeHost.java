// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import io.github.jaeseongs95.commons.process.ToolProcess;

/** A host of a test: the tools of Windows or of Linux as empty files, and answers in place of their runs. */
final class FakeHost {

    static final Duration QUERY = Duration.ofSeconds(11);
    static final Duration MANAGE = Duration.ofSeconds(22);
    static final Duration CONTROL = Duration.ofSeconds(33);

    /** What a run of a tool answers. */
    @FunctionalInterface
    interface Answers {
        ToolProcess.Result answer(List<String> command) throws IOException, InterruptedException;
    }

    /** Every command that was run, in the order the runs began. */
    final List<ToolProcess.Command> ran = Collections.synchronizedList(new ArrayList<>());
    private final SystemTools tools;

    private FakeHost(SystemTools tools) {
        this.tools = tools;
    }

    static FakeHost windows(Path root) throws IOException {
        Path folder = Files.createDirectories(root.resolve("system32"));
        for (String name : List.of("sc.exe", "schtasks.exe")) {
            Files.writeString(folder.resolve(name), name);
        }
        return new FakeHost(new SystemTools(List.of(), Optional.of(folder)));
    }

    static FakeHost linux(Path root, String... names) throws IOException {
        Path folder = Files.createDirectories(root.resolve("bin"));
        for (String name : names) {
            if (!Files.writeString(folder.resolve(name), name).toFile().setExecutable(true)) {
                throw new IOException("cannot let " + name + " be run");
            }
        }
        return new FakeHost(new SystemTools(List.of(folder), Optional.empty()));
    }

    SystemTools tools() {
        return tools;
    }

    ServiceCommands commands(Answers answers) {
        return new ServiceCommands(command -> {
            ran.add(command);
            return answers.answer(command.command());
        }, tools, ToolProcess.Environment.inherited().removingPrefixes(Set.of("LD_PRELOAD")), null, QUERY, MANAGE, CONTROL, Duration.ofSeconds(1),
                Duration.ofSeconds(2));
    }

    /** The words of each run after the program. */
    List<List<String>> arguments() {
        return ran.stream().map(command -> command.command().subList(1, command.command().size())).toList();
    }

    static ToolProcess.Result ok(String stdout) {
        return result(0, stdout, false);
    }

    static ToolProcess.Result failed(int exitCode) {
        return result(exitCode, "", false);
    }

    static ToolProcess.Result timedOut() {
        return result(-1, "", true);
    }

    private static ToolProcess.Result result(int exitCode, String stdout, boolean timedOut) {
        ToolProcess.Captured out = new ToolProcess.Captured(stdout.getBytes(StandardCharsets.UTF_8), false);
        return new ToolProcess.Result(timedOut ? OptionalInt.empty() : OptionalInt.of(exitCode), out, new ToolProcess.Captured(new byte[0], false), timedOut, false, true,
                List.of());
    }
}
