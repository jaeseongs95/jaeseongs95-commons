// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Utf8Boundary;
import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.process.ProcessTree;
import io.github.jaeseongs95.commons.process.ProgramLocator;
import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.process.ToolRunner;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.securefiles.PrivateTemp;

/** {@link UserAutostart} over the program of the scheduler that was found. */
final class SystemUserAutostart implements UserAutostart {

    private static final char BYTE_ORDER_MARK = '\uFEFF';

    private final SchedulerKind kind;
    /** Null where the system has no scheduler. */
    private final @Nullable Path program;
    private final ToolRunner tools;
    private final Limits limits;

    private SystemUserAutostart(SchedulerKind kind, @Nullable Path program, ToolRunner tools, Limits limits) {
        this.kind = kind;
        this.program = program;
        this.tools = tools;
        this.limits = limits;
    }

    static SystemUserAutostart probe(List<Path> searchDirectories, ToolRunner tools, Limits limits) {
        Objects.requireNonNull(tools, "tools");
        Objects.requireNonNull(limits, "limits");
        Map<String, String> searched = Map.of("PATH",
                List.copyOf(searchDirectories).stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator)));
        ProgramLocator locator = new ProgramLocator();
        for (SchedulerKind candidate : List.of(SchedulerKind.SCHTASKS, SchedulerKind.SYSTEMD_USER, SchedulerKind.LAUNCHD)) {
            Path found = locator.onPath(programOf(candidate), searched).orElse(null);
            if (found != null) {
                return new SystemUserAutostart(candidate, found, tools, limits);
            }
        }
        return new SystemUserAutostart(SchedulerKind.NONE, null, tools, limits);
    }

    private static String programOf(SchedulerKind kind) {
        return switch (kind) {
            case SCHTASKS -> "schtasks.exe";
            case SYSTEMD_USER -> "systemctl";
            case LAUNCHD -> "launchctl";
            case NONE -> throw unsupported();
        };
    }

    @Override
    public SchedulerKind kind() {
        return kind;
    }

    @Override
    public void register(AutostartEntry entry) throws IOException, InterruptedException {
        Objects.requireNonNull(entry, "entry");
        switch (kind) {
            case SCHTASKS -> registerWindowsTask(entry);
            case SYSTEMD_USER -> {
                requireSucceeded(run("--user", "daemon-reload"), "autostart daemon-reload");
                requireSucceeded(run("--user", "enable", "--now", serviceUnit(entry.name())), "autostart register");
            }
            case LAUNCHD -> requireSucceeded(run("load", "-w", launchdFile(entry).toString()), "autostart register");
            case NONE -> throw unsupported();
        }
    }

    /** Registers the task from a file: only there the logon can be that of one user, which a user may register without elevation. */
    private void registerWindowsTask(AutostartEntry entry) throws IOException, InterruptedException {
        String user = ProcessAccount.name().orElseThrow(() -> new IOException("the account of this process is not known"));
        Path folder = PrivateTemp.directory("autostart-");
        Path definition = folder.resolve("task.xml");
        try {
            Files.writeString(definition, BYTE_ORDER_MARK + AutostartFiles.windowsTask(entry, user), StandardCharsets.UTF_16LE,
                    StandardOpenOption.CREATE_NEW);
            requireSucceeded(run("/Create", "/F", "/TN", entry.name(), "/XML", definition.toString()), "autostart register");
        } finally {
            discard(definition);
            discard(folder);
        }
    }

    @Override
    public void remove(String name) throws IOException, InterruptedException {
        AutostartEntry.requireName(name);
        ToolProcess.Result result = switch (kind) {
            case SCHTASKS -> run("/Delete", "/F", "/TN", name);
            case SYSTEMD_USER -> run("--user", "disable", "--now", serviceUnit(name));
            case LAUNCHD -> run("remove", name);
            case NONE -> throw unsupported();
        };
        requireSucceeded(result, "autostart remove");
    }

    @Override
    public boolean isRegistered(String name) throws IOException, InterruptedException {
        AutostartEntry.requireName(name);
        ToolProcess.@Nullable Result result = switch (kind) {
            case SCHTASKS -> run("/Query", "/TN", name);
            case SYSTEMD_USER -> run("--user", "is-enabled", serviceUnit(name));
            case LAUNCHD -> run("list", name);
            case NONE -> null;
        };
        if (result == null) {
            return false;
        }
        if (result.timedOut()) {
            throw new IOException("autostart status check timed out");
        }
        return result.exitCode().orElseThrow() == 0;
    }

    private ToolProcess.Result run(String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(arguments.length + 1);
        command.add(Objects.requireNonNull(program, "program").toString());
        command.addAll(List.of(arguments));
        ToolProcess.Result result = tools.run(ToolProcess.Command.of(command, limits.timeout(), limits.grace(), limits.endWait())
                .withOutput(ToolProcess.Capture.bytes(limits.maxOutputBytes(), ToolProcess.Overflow.KEEP_HEAD), ToolProcess.Capture.mergedIntoStdout()));
        if (!result.survivors().isEmpty()) {
            System.getLogger(SystemUserAutostart.class.getName()).log(System.Logger.Level.WARNING,
                    "Processes of an ended run of the scheduler are still running: {0}", ProcessTree.describe(result.survivors()));
        }
        return result;
    }

    private static void requireSucceeded(ToolProcess.Result result, String operation) throws IOException {
        if (result.timedOut()) {
            throw new IOException(operation + " timed out");
        }
        int exitCode = result.exitCode().orElseThrow();
        if (exitCode != 0) {
            String output = Utf8Boundary.decode(result.stdout().bytes()).strip();
            if (result.stdout().truncated()) {
                output += " [output cut after " + result.stdout().bytes().length + " bytes]";
            }
            throw new IOException(operation + " failed with exit code " + exitCode + (output.isBlank() ? "" : ": " + output.strip()));
        }
    }

    /** Deletes the path; one that is still in use is only told, because the outcome of the run counts. */
    private static void discard(Path path) {
        try {
            PinnedDirectory.discard(path);
        } catch (IOException inUse) {
            System.getLogger(SystemUserAutostart.class.getName()).log(System.Logger.Level.WARNING, "A temporary path is left behind: " + path, inUse);
        }
    }

    private static String serviceUnit(String name) {
        return name + ".service";
    }

    /** launchctl knows no "--", so a relative name with a dash in front would be read as an option. */
    private static Path launchdFile(AutostartEntry entry) {
        Path file = entry.definitionFile();
        if (file == null || !file.isAbsolute()) {
            throw new IllegalArgumentException("launchd registration requires an absolute definitionFile");
        }
        return file;
    }

    private static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException("No supported user autostart scheduler is available");
    }
}
