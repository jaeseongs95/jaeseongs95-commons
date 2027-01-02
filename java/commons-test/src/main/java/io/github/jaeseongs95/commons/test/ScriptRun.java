// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * One run of a script of a repository by bash: what it answered and what it wrote. A test finds the shell with
 * {@link HostShells#bash()} and decides itself whether to skip where there is none.
 *
 * @param exit   the exit code
 * @param output the lines of the standard output and of the standard error, as the script wrote them, in UTF-8
 */
public record ScriptRun(int exit, List<String> output) {
    private static final Duration END = Duration.ofSeconds(60);

    /**
     * Keeps a copy of the lines.
     */
    public ScriptRun {
        output = List.copyOf(output);
    }

    /**
     * Runs a script in a folder and waits until it ends. Its standard input is closed, so a script that reads it gets the end of
     * it at once. The variables are set over the ones of this process, without regard to the case of their names. What the script
     * started and left running is ended with it.
     *
     * @param bash        the shell
     * @param script      the script file
     * @param folder      the working directory
     * @param environment the variables to set
     * @param arguments   the arguments of the script
     * @return what the run answered
     * @throws IOException          if starting the shell or reading its output fails
     * @throws InterruptedException if interrupted while waiting
     * @throws AssertionError       if the script does not end within a minute
     */
    public static ScriptRun bash(Path bash, Path script, Path folder, Map<String, String> environment, String... arguments)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(bash.toString(), script.toString()));
        command.addAll(List.of(arguments));
        ProcessBuilder builder = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true);
        ChildEnvironment.putAll(builder.environment(), environment);
        // A file and not a pipe: a process that the script leaves running holds its output open.
        Path written = Files.createTempFile("script-", ".out");
        try {
            builder.redirectOutput(written.toFile());
            int exit;
            try (ChildProcesses children = new ChildProcesses(END)) {
                Process process = children.start(builder);
                process.getOutputStream().close();
                if (!process.waitFor(END.toMillis(), TimeUnit.MILLISECONDS)) {
                    throw new AssertionError("the script did not end within " + END + ": " + command);
                }
                exit = process.exitValue();
            }
            return new ScriptRun(exit, new String(Files.readAllBytes(written), StandardCharsets.UTF_8).lines().toList());
        } finally {
            Files.deleteIfExists(written);
        }
    }
}
