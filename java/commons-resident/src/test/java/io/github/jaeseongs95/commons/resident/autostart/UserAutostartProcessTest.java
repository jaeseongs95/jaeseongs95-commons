// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.process.ToolRunner;
import io.github.jaeseongs95.commons.test.ChildJvm;
import io.github.jaeseongs95.commons.test.ChildProcesses;

/** The runs of a scheduler against real child processes: a Java program stands in the place of the program of the scheduler. */
@VeridgerKind("CLI")
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class UserAutostartProcessTest {

    private static final Duration LONG = Duration.ofSeconds(60);

    @TempDir
    private Path temp;

    // TODO-CASE a scheduler that fails is reported with its exit code and its error output
    @Test
    void reportsTheErrorOutputOfAFailure() {
        assertThatThrownBy(() -> autostart(LONG, FailsUnread.class).remove("example"))
                .isInstanceOf(IOException.class)
                .hasMessageStartingWith("autostart remove failed with exit code 3: ").hasMessageContaining("no key folder");
    }

    // TODO-CASE a message in the encoding of the system, as the tools of Windows write it, is readable
    @Test
    void readsAMessageInTheEncodingOfTheSystem() {
        assertThatThrownBy(() -> autostart(LONG, RefusesInTheSystemEncoding.class).remove("example"))
                .isInstanceOf(IOException.class).hasMessageContaining(RefusesInTheSystemEncoding.message());
    }

    // TODO-CASE both outputs are read to the end and kept up to the limit
    @Test
    void boundsALargeOutput() {
        assertThatThrownBy(() -> autostart(LONG, Floods.class).remove("example"))
                .isInstanceOf(IOException.class).hasMessageContaining("begin")
                .hasMessageEndingWith(" [output cut after 65536 bytes]")
                .satisfies(failure -> assertThat(failure.getMessage().length()).isLessThan(66_000));
    }

    // TODO-CASE a run over its time limit is gone with its descendants when the call returns
    @Test
    void aTimeLimitEndsTheWholeTree() throws Exception {
        Path pidFile = temp.resolve("pid");
        try (ChildProcesses started = new ChildProcesses(LONG)) {
            // the program only ends with its limit: the first limits are short, and a busy machine gets a longer one to start its descendant
            Duration limit = Duration.ofSeconds(1);
            do {
                limit = limit.multipliedBy(2);
                UserAutostart autostart = autostart(limit, LeavesDescendant.class, pidFile.toString(), "wait");
                assertThatThrownBy(() -> autostart.isRegistered("example")).hasMessage("autostart status check timed out");
            } while (!written(pidFile) && limit.compareTo(LONG) < 0);

            started.track(pid(pidFile));
            assertThat(alive(pidFile)).isFalse();
        }
    }

    // TODO-CASE a descendant that keeps the output open does not hold the call
    @Test
    void anOpenOutputDoesNotHoldTheCall() throws Exception {
        Path pidFile = temp.resolve("pid");
        try (ChildProcesses started = new ChildProcesses(LONG)) {
            assertThat(autostart(LONG, LeavesDescendant.class, pidFile.toString(), "leave").isRegistered("example")).isTrue();

            started.track(pid(pidFile));
            assertThat(alive(pidFile)).as("the call returned before the descendant ended").isTrue();
        }
    }

    private UserAutostart autostart(Duration timeout, Class<?> program, String... arguments) {
        FakeSchedulers.program(temp, "systemctl");
        ToolRunner child = command -> ToolProcess.run(new ToolProcess.Command(
                ChildJvm.running(program).arguments(arguments).argumentFileIn(temp).command(), command.directory(), command.environment(),
                command.stdin(), command.stdout(), command.stderr(), command.timeout(), command.grace(), command.endWait(), command.leftovers()));
        return UserAutostart.of(List.of(temp), child,
                new UserAutostart.Limits(timeout, Duration.ofSeconds(1), Duration.ofSeconds(5), 64 * 1024));
    }

    private static boolean written(Path file) throws IOException {
        return Files.exists(file) && Files.size(file) > 0;
    }

    private static boolean alive(Path pidFile) throws IOException {
        return ProcessHandle.of(pid(pidFile)).map(ProcessHandle::isAlive).orElse(false);
    }

    private static long pid(Path pidFile) throws IOException {
        return Long.parseLong(Files.readString(pidFile, StandardCharsets.UTF_8));
    }

    static final class FailsUnread {
        static void main() {
            System.err.println("no key folder");
            System.exit(3);
        }
    }

    static final class RefusesInTheSystemEncoding {
        static void main() {
            byte[] message = message().getBytes(encoding());
            System.err.write(message, 0, message.length);
            System.err.flush();
            System.exit(1);
        }

        private static Charset encoding() {
            return Charset.forName(System.getProperty("native.encoding"));
        }

        /** The refusal of a Korean Windows where the encoding has these letters. */
        static String message() {
            String korean = "액세스가 거부되었습니다.";
            return encoding().newEncoder().canEncode(korean) ? korean : "Access is denied.";
        }
    }

    static final class Floods {
        static void main() {
            System.out.print("begin");
            System.out.print("o".repeat(1024 * 1024));
            System.err.print("e".repeat(1024 * 1024));
            System.exit(2);
        }
    }

    /** Starts a process that inherits the output and sleeps, and then waits for it or leaves it running. */
    static final class LeavesDescendant {
        static void main(String[] args) throws IOException, InterruptedException {
            Process descendant = new ProcessBuilder(ChildJvm.javaProgram().toString(), "-cp", System.getProperty("java.class.path"),
                    Sleeps.class.getName()).inheritIO().start();
            Files.writeString(Path.of(args[0]), Long.toString(descendant.pid()), StandardCharsets.UTF_8);
            System.out.println("started");
            if ("wait".equals(args[1])) {
                descendant.waitFor();
            }
        }
    }

    static final class Sleeps {
        static void main() throws InterruptedException {
            if (new CountDownLatch(1).await(90, TimeUnit.SECONDS)) {
                throw new IllegalStateException("nothing opens this latch");
            }
        }
    }
}
