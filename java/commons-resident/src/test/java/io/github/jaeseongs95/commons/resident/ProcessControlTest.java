// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ChildProcesses;

/** A process is the program that wrote the address only if its pid and its start time are the ones in it. */
@VeridgerKind("CLI")
class ProcessControlTest {

    private static final Duration STUCK = Duration.ofSeconds(60);

    private final ProcessControl processes = ProcessControl.system();

    private static TestAddress address(long pid, long start) {
        return new TestAddress(1, pid, start, "b", TestAddress.SECRET);
    }

    // TODO-CASE This process is live with its own start time, and not with that of another moment (a reused pid) or with none.
    @Test
    @DisplayName("a reused pid is not the program")
    void aReusedPidIsNotTheProgram() {
        long pid = ProcessHandle.current().pid();
        long start = ProcessControl.startOfCurrent();
        assertThat(start).as("the platform tells the start time of the process").isPositive();

        assertThat(processes.isLive(address(pid, start))).isTrue();
        assertThat(processes.isLive(address(pid, start + 1))).as("the number is the same, the process is another").isFalse();
        assertThat(processes.isLive(address(pid, start - 60_000))).isFalse();
        assertThat(processes.isLive(address(pid, 0))).as("the program writes its start time where the platform tells it").isFalse();
    }

    // TODO-CASE A process that has ended is not live, and destroy leaves a process with another start time alone.
    @Test
    @DisplayName("a dead pid is not live, and a stranger is not destroyed")
    void aDeadPidIsNotLiveAndAStrangerIsNotDestroyed() throws IOException, InterruptedException {
        try (ChildProcesses children = new ChildProcesses(STUCK)) {
            Process child = children.start(new ProcessBuilder(java(), "-version").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD));
            TestAddress ofChild = address(child.pid(), child.info().startInstant().map(Instant::toEpochMilli).orElse(0L));
            assertThat(child.waitFor(STUCK)).isTrue();
            assertThat(processes.isLive(ofChild)).isFalse();
        }

        processes.destroy(address(ProcessHandle.current().pid(), ProcessControl.startOfCurrent() + 1));
        assertThat(ProcessHandle.current().isAlive()).as("this process was not destroyed").isTrue();
    }

    // TODO-CASE Destroy ends the process that the address names.
    @Test
    @DisplayName("destroy ends the program of the address")
    void destroyEndsTheProgram() throws IOException, InterruptedException {
        try (ChildProcesses children = new ChildProcesses(STUCK)) {
            // it waits for input that does not come
            Process child = children.start(new ProcessBuilder(java(), "-cp", System.getProperty("java.class.path"), WaitForInput.class.getName()));
            TestAddress ofChild = address(child.pid(), child.info().startInstant().orElseThrow().toEpochMilli());

            processes.destroy(ofChild);

            assertThat(child.waitFor(STUCK)).isTrue();
        }
    }

    /** A program that ends when its input does. */
    public static final class WaitForInput {

        private WaitForInput() {
        }

        public static void main(String[] args) throws IOException {
            System.in.transferTo(java.io.OutputStream.nullOutputStream());
        }
    }

    private static String java() {
        return java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }
}
