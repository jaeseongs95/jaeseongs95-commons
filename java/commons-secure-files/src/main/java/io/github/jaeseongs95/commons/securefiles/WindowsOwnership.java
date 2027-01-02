// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import io.github.jaeseongs95.commons.base.Utf8Boundary;
import io.github.jaeseongs95.commons.process.EnvironmentNames;
import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.process.ToolRunner;
import io.github.jaeseongs95.commons.process.WindowsPrograms;

/** What the JDK cannot do with the owner of a file on Windows, done by the tool that Windows brings for it. */
public final class WindowsOwnership {

    private WindowsOwnership() {
    }

    /**
     * Makes the group of the administrators the owner of a path, also of one whose access list gives them nothing, with {@code takeown} of the system folder of Windows. The tool
     * does not get the variables that load code into a process.
     *
     * @param path the file or folder
     * @param runner runs the tool: {@code ToolProcess::run}
     * @param environment the variables of this process, which name the Windows folder
     * @param timeout how long the tool may run
     * @param grace how long its processes get to end by themselves when they are ended
     * @param endWait how long the end of a killed process and the rest of the output are waited for
     * @throws AccessDeniedException when the tool refuses, with what it said
     * @throws IOException when {@code SystemRoot} names no usable Windows folder, or the tool cannot be run or does not end in time
     * @throws InterruptedIOException when the thread is interrupted, which is then marked again
     */
    public static void giveToAdministrators(Path path, ToolRunner runner, Map<String, String> environment, Duration timeout, Duration grace, Duration endWait) throws IOException {
        String takeown = WindowsPrograms.system32(environment)
                .orElseThrow(() -> new IOException("the environment variable SystemRoot names no absolute Windows folder"))
                .resolve("takeown.exe").toString();
        ToolProcess.Command command = ToolProcess.Command.of(List.of(takeown, "/f", path.toString(), "/a"), timeout, grace, endWait)
                .inDirectory(path.toAbsolutePath().getParent())
                .withEnvironment(ToolProcess.Environment.inherited().removingPrefixes(EnvironmentNames.CODE_INJECTION))
                .withOutput(ToolProcess.Capture.discard(), ToolProcess.Capture.bytes(Integer.MAX_VALUE, ToolProcess.Overflow.KEEP_HEAD));
        ToolProcess.Result result;
        try {
            result = runner.run(command);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted while " + path + " was taken over");
        }
        if (result.timedOut()) {
            throw new IOException("takeown did not end in time for " + path);
        }
        if (result.exitCode().orElse(-1) != 0) {
            throw new AccessDeniedException(path.toString(), null, Utf8Boundary.decode(result.stderr().bytes()).strip());
        }
    }
}
