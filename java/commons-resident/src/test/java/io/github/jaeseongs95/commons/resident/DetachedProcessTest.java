// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.ChildEnvironment;
import io.github.jaeseongs95.commons.test.ChildProcesses;

/**
 * On POSIX hosts a detached program is started in a session of its own, so that a terminal that is closed (it hangs up the session that the starter ran in) does not end it.
 * The programs here are shell scripts; the session and the process group of a process are read with {@code ps -o sid= -o pgid=}, so those tests run where {@code ps} knows
 * the session (Linux) and are skipped elsewhere.
 */
@VeridgerKind("CLI")
class DetachedProcessTest {

    /** Closed after each test, before its folder is deleted: the programs that a test started are ended, also when it failed. */
    private final ChildProcesses children = new ChildProcesses(Duration.ofSeconds(60));

    @AfterEach
    void endThePrograms() {
        children.close();
    }

    private List<String> ps(long pid) throws Exception {
        Process process = children.start(new ProcessBuilder("ps", "-o", "sid=", "-o", "pgid=", "-p", Long.toString(pid))
                .redirectErrorStream(true));
        String output;
        try (BufferedReader processReader = process.inputReader(StandardCharsets.UTF_8)) {
            output = processReader.lines().collect(Collectors.joining(" ")).strip();
        }
        assertThat(process.waitFor(20, TimeUnit.SECONDS)).isTrue();
        return process.exitValue() == 0 && !output.isEmpty() ? List.of(output.split("\\s+")) : List.of();
    }

    private List<String> requirePs() throws Exception {
        Assumptions.assumeTrue(Files.isExecutable(Path.of("/bin/ps")) || Files.isExecutable(Path.of("/usr/bin/ps")), "needs ps");
        List<String> own = ps(ProcessHandle.current().pid());
        Assumptions.assumeTrue(own.size() == 2 && !"0".equals(own.getFirst()), "needs a POSIX host whose ps knows the session");
        return own;
    }

    private static Path script(Path file, String body) throws IOException {
        Files.writeString(file, "#!/bin/sh\n" + body, StandardCharsets.UTF_8);
        assertThat(file.toFile().setExecutable(true)).isTrue();
        return file;
    }

    /** Waits until the script has written its whole line to the file (an echo writes the line with its end in one write). */
    private static void awaitFile(Path file) throws Exception {
        Awaiting.until(() -> Files.exists(file) && Files.readString(file).endsWith("\n"), Duration.ofSeconds(20), "the line of " + file);
    }

    // TODO-CASE A detached program is started in a session and a process group of its own, not those of the starter.
    @Test
    @DisplayName("a detached program leads a session of its own")
    void theProgramIsStartedInASessionOfItsOwn(@TempDir Path dir) throws Exception {
        List<String> client = requirePs();
        Path written = dir.resolve("where.txt");
        // writes its pid, session and process group, then stays
        Path program = script(dir.resolve("program"), "echo \"$$ $(ps -o sid= -o pgid= -p $$)\" > '" + written + ".tmp'\nmv '" + written
                + ".tmp' '" + written + "'\nexec sleep 30\n");

        try (DetachedProcess.Started started = DetachedProcess.start(List.of(program.toString()), System.getenv(), dir, dir.resolve("log"))) {
            awaitFile(written);
            String[] facts = Files.readString(written).strip().split("\\s+");
            long pid = Long.parseLong(facts[0]);
            children.track(pid);
            assertThat(started.isAlive()).isTrue();
            assertThat(facts[1]).as("the session of the program is not the session of the starter").isNotEqualTo(client.get(0));
            assertThat(facts[2]).as("the process group of the program is not the group of the starter").isNotEqualTo(client.get(1));
            assertThat(facts[1]).as("the program leads its own session").isEqualTo(Long.toString(pid));
        }
    }

    // TODO-CASE A detached program gets exactly the environment it is given, its output is appended to the log, and its exit code is told.
    @Test
    @DisplayName("the output goes to the end of the log and the exit code is told")
    void theOutputIsAppendedToTheLog(@TempDir Path dir) throws Exception {
        Path log = Files.writeString(dir.resolve("program.log"), "before\n");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();

        try (DetachedProcess.Started started = DetachedProcess.start(List.of(java, "-version"), Map.copyOf(System.getenv()), dir, log)) {
            Awaiting.until(() -> !started.isAlive(), Duration.ofSeconds(60), "the end of the program");
            assertThat(started.exitValue()).isZero();
        }

        assertThat(Files.readString(log)).startsWith("before\n").contains("version");
    }

    // TODO-CASE An executable file named by a path that is not absolute is no POSIX shell of the host; the same file by its absolute path is one.
    @Test
    @DisplayName("only an absolute path is the shell of the host")
    void onlyAnAbsolutePathIsTheShellOfTheHost() throws IOException {
        Path java = Path.of(ProcessHandle.current().info().command().orElseThrow());
        // a path read against the current folder, as /bin/sh is read against the current drive where the file system has drives
        Path relative = Path.of("build", "tmp", "posix-shell-probe-" + ProcessHandle.current().pid());
        Files.createDirectories(relative.getParent());
        Files.copy(java, relative, StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
        try {
            assertThat(Files.isExecutable(relative)).as("the copy is executable").isTrue();
            assertThat(DetachedProcess.hasPosixShell(relative)).isFalse();
            assertThat(DetachedProcess.hasPosixShell(relative.toAbsolutePath())).isTrue();
        } finally {
            Files.deleteIfExists(relative);
        }
    }

    // TODO-CASE The command that detaches is sh -c with the fixed script and the program behind it, as stored at installations.
    @Test
    @DisplayName("the detach command is stable")
    void theDetachCommandIsStable() {
        assertThat(DetachedProcess.detached(List.of("a", "b"))).containsExactly("/bin/sh", "-c",
                "if command -v setsid >/dev/null 2>&1; then exec setsid \"$@\"; elif command -v perl >/dev/null 2>&1; then "
                        + "exec perl -MPOSIX -e 'defined POSIX::setsid() or die; exec @ARGV or die' \"$@\"; else trap '' HUP; exec \"$@\"; fi",
                "sh", "a", "b");
    }

    /** Runs the detach script with the PATH of the test; the program is a script of the test. */
    private Process runDetached(Path program, String path) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(DetachedProcess.detached(List.of(program.toString())))
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        ChildEnvironment.put(builder.environment(), "PATH", path);
        return children.start(builder);
    }

    // TODO-CASE On a host with neither setsid nor perl the program ignores SIGHUP, which a closed terminal sends (the one thing that remains).
    @Test
    @DisplayName("on a host with neither setsid nor perl the program ignores SIGHUP, which a closed terminal sends (the one thing that remains)")
    void withoutSetsidTheProgramIgnoresHangup(@TempDir Path dir) throws Exception {
        requirePs();
        Path pidFile = dir.resolve("pid.txt");
        Path aliveFile = dir.resolve("alive.txt");
        Path goFile = dir.resolve("go.txt");
        // with an empty PATH no command is found but the ones by absolute path: the program waits until the signal was sent, then
        // says that it lives
        Path program = script(dir.resolve("program"), "echo $$ > '" + pidFile + "'\nwhile [ ! -e '" + goFile
                + "' ]; do /bin/sleep 0.1; done\necho alive > '" + aliveFile + "'\n");

        Process process = runDetached(program, dir.resolve("empty").toString());
        awaitFile(pidFile);
        String pid = Files.readString(pidFile).strip();
        children.track(Long.parseLong(pid));
        Process hangup = children.start(new ProcessBuilder("kill", "-HUP", pid));
        assertThat(hangup.waitFor(20, TimeUnit.SECONDS)).isTrue();
        assertThat(hangup.exitValue()).as("the program was there to get the signal").isZero();
        Files.createFile(goFile);

        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        assertThat(aliveFile).as("the program lived on after SIGHUP").exists();
    }

    // TODO-CASE On a host without the setsid command the program still leads a session of its own, through the setsid of Perl.
    @Test
    @DisplayName("on a host without the setsid command the program still leads a session of its own, through the setsid of Perl")
    void withoutTheSetsidCommandPerlMakesTheSession(@TempDir Path dir) throws Exception {
        List<String> client = requirePs();
        Path perl = Path.of("/usr/bin/perl");
        Path psCommand = Path.of("/bin/ps");
        Assumptions.assumeTrue(Files.isExecutable(perl) && Files.isExecutable(psCommand), "needs perl and ps");
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Files.createSymbolicLink(bin.resolve("perl"), perl);
        Path written = dir.resolve("session.txt");
        Path program = script(dir.resolve("program"), "echo \"$$ $(/bin/ps -o sid= -p $$)\" > '" + written + "'\n");

        Process process = runDetached(program, bin.toString());

        assertThat(process.waitFor(20, TimeUnit.SECONDS)).isTrue();
        String[] facts = Files.readString(written).strip().split("\\s+");
        assertThat(facts[1]).as("the program is the leader of its session").isEqualTo(facts[0]);
        assertThat(facts[1]).isNotEqualTo(client.getFirst());
    }
}
