// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.process.EnvironmentNames;
import io.github.jaeseongs95.commons.process.ProgramLocator;
import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.ChildProcesses;

/**
 * The start at sign-in with the scheduler of the system itself. The registration is one of the account that runs the test, so the test runs only on the account of a CI job, which
 * nobody uses. The entry has a name of its own in each run.
 */
@VeridgerKind("CLI")
@EnabledIfEnvironmentVariable(named = "CI", matches = "true", disabledReason = "it registers a program in the account that runs it")
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class RealSchedulerTest {

    private static final Duration LONG = Duration.ofSeconds(60);

    @TempDir
    private Path temp;

    // TODO-CASE the scheduler of the system takes the entry, runs the start of the program with it, and knows nothing of it after its removal
    @Test
    void theSchedulerRunsWhatIsRegistered() throws Exception {
        List<Path> searched = new ArrayList<>(List.of(Path.of("/usr/bin"), Path.of("/bin")));
        EnvironmentNames.find(System.getenv(), "SystemRoot", true).ifPresent(root -> searched.add(Path.of(root.getValue(), "System32")));
        UserAutostart autostart = UserAutostart.of(searched, ToolProcess::run, FakeSchedulers.LIMITS);
        SchedulerKind kind = autostart.kind();
        Assumptions.assumeTrue(kind != SchedulerKind.NONE, "this system has no scheduler");

        String name = "commons-autostart-test-" + UUID.randomUUID();
        Path folder = Files.createDirectory(temp.toRealPath().resolve("a folder"));
        Path jar = program(folder.resolve("program.jar"));
        Path java = ProgramLocator.currentJava().orElseThrow();
        Path launcher = kind == SchedulerKind.SCHTASKS ? AutostartFiles.windowlessLauncher(java) : java;
        List<String> command = List.of(launcher.toString(), "-jar", jar.toString());
        List<String> start = List.of(launcher.toString(), "-jar", jar.toString(), "start");
        Path definition = switch (kind) {
            case SYSTEMD_USER -> AutostartFiles.systemdUnitPath(configFolderOfTheUserManager(), name);
            case LAUNCHD -> folder.resolve(name + ".plist");
            case SCHTASKS, NONE -> null;
        };
        Path mark = folder.resolve("start");
        try (ChildProcesses started = new ChildProcesses(LONG)) {
            try {
                if (kind == SchedulerKind.SYSTEMD_USER) {
                    AutostartFiles.write(definition, AutostartFiles.systemdUnit("A test of the start at sign-in.", "Test program", command, "start", "stop", Duration.ofSeconds(120)));
                } else if (kind == SchedulerKind.LAUNCHD) {
                    AutostartFiles.write(definition, AutostartFiles.launchdPlist(name, start));
                }
                autostart.register(new AutostartEntry(name, start, folder, "Test program", definition));
                assertThat(autostart.isRegistered(name)).isTrue();
                if (kind == SchedulerKind.SCHTASKS) {
                    // systemd and launchd start the program with its registration; a task waits for the next logon, or for this
                    assertThat(run(List.of("schtasks.exe", "/Run", "/TN", name)).exitCode()).hasValue(0);
                }
                Awaiting.until(() -> Files.exists(mark), LONG, "the scheduler runs the start of the program");
            } finally {
                if (autostart.isRegistered(name)) {
                    autostart.remove(name);
                }
                if (definition != null) {
                    AutostartFiles.delete(definition);
                }
                if (Files.exists(mark)) {
                    ofMark(mark).ifPresent(started::track);
                }
                // the program holds its jar, on Windows a moment longer than it runs
                started.release(folder);
            }
        }
        assertThat(autostart.isRegistered(name)).isFalse();
    }

    /** The folder in which the user manager of systemd looks for units: a test has a home of its own, which the manager does not know. */
    private static Path configFolderOfTheUserManager() throws IOException, InterruptedException {
        List<String> variables = new String(run(List.of("systemctl", "--user", "show-environment")).stdout().bytes(), StandardCharsets.UTF_8)
                .lines().toList();
        Optional<Path> configured = value(variables, "XDG_CONFIG_HOME").map(Path::of);
        return configured.orElseGet(() -> Path.of(value(variables, "HOME").orElseThrow(), ".config"));
    }

    private static Optional<String> value(List<String> variables, String name) {
        return variables.stream().filter(line -> line.startsWith(name + "=")).map(line -> line.substring(name.length() + 1)).findFirst();
    }

    private static ToolProcess.Result run(List<String> command) throws IOException, InterruptedException {
        return ToolProcess.run(ToolProcess.Command.of(command, LONG, Duration.ofSeconds(5), Duration.ofSeconds(5))
                .withOutput(ToolProcess.Capture.bytes(1 << 20, ToolProcess.Overflow.KEEP_HEAD), ToolProcess.Capture.discard()));
    }

    /** The process that wrote the mark, while it is there: another one that has its id by now started at another time. */
    private static Optional<ProcessHandle> ofMark(Path mark) throws IOException {
        List<String> written = Files.readAllLines(mark);
        return ProcessHandle.of(Long.parseLong(written.getFirst())).filter(process -> startOf(process).equals(written.getLast()));
    }

    private static String startOf(ProcessHandle process) {
        return process.info().startInstant().map(Instant::toString).orElse("");
    }

    /** A jar whose program leaves its process id and the time of its start beside the jar, in a file with the name of its argument. */
    private static Path program(Path jar) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, Marks.class.getName());
        String type = Marks.class.getName().replace('.', '/') + ".class";
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest);
                InputStream code = Objects.requireNonNull(Marks.class.getClassLoader().getResourceAsStream(type))) {
            out.putNextEntry(new JarEntry(type));
            code.transferTo(out);
        }
        return jar;
    }

    static final class Marks {
        static void main(String[] arguments) throws IOException, URISyntaxException {
            Path jar = Path.of(Marks.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            // whoever sees the file reads all of it; the jar holds this class alone, so nothing of the test is called here
            ProcessHandle own = ProcessHandle.current();
            Path written = Files.write(jar.resolveSibling(arguments[0] + ".part"), List.of(Long.toString(own.pid()),
                    own.info().startInstant().map(Instant::toString).orElse("")));
            Files.move(written, jar.resolveSibling(arguments[0]), StandardCopyOption.ATOMIC_MOVE);
        }
    }
}
