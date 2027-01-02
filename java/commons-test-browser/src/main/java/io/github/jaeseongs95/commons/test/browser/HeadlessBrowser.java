// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import io.github.jaeseongs95.commons.files.FileNames;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.process.ProcStat;
import io.github.jaeseongs95.commons.process.ProcessTree;
import org.junit.jupiter.api.Assumptions;
import org.jspecify.annotations.Nullable;

/**
 * Finds and runs a headless browser.
 *
 * <p>The browser is looked up in the list of places the caller states: absolute local paths of the host only, so that no entry is resolved against the current drive or folder. A run
 * always ends with the whole process tree of the browser stopped and its profile removed, also when it fails, times out or is interrupted; the first failure is the one reported.
 *
 * <p>Where a child keeps the id of its parent after the parent has ended, the processes of the tree are found by reading the children of each stopped one once it has ended. Where a
 * child whose parent ends is handed to another process, it is no longer a child of anything the run knows; there the browser is started in a process group of its own (a new session,
 * through {@code setsid}, or through {@code perl} where there is no {@code setsid}), every process it starts is in that group unless it leaves it, and every process of the group is
 * stopped until none is left in it. Which of the two a host does is told by whether such a starter is there.
 */
public final class HeadlessBrowser {

    private static final String INVALID_SEGMENT_CHARS = "<>:\"/\\|?*";
    /** The programs that start a command as the first process of a new process group, in the order they are tried. */
    static final List<List<String>> GROUP_STARTERS = List.of(
            List.of("/usr/bin/setsid", "--"),
            List.of("/bin/setsid", "--"),
            List.of("/usr/bin/perl", "-e", "setpgrp(0, 0) or die \"setpgrp: $!\\n\"; exec { $ARGV[0] } @ARGV; "
                    + "die \"exec $ARGV[0]: $!\\n\";", "--"));
    private static final Duration GROUP_POLL = Duration.ofMillis(50);

    private HeadlessBrowser() {
    }

    /**
     * The first of the candidates that is a clean absolute local path of this host and can be run.
     *
     * @param candidates the places where the browser may be, in the order they are looked at
     * @return the program
     * @throws AssertionError when there is none: the test fails
     */
    public static String executable(List<String> candidates) {
        return find(candidates).orElseThrow(() -> new AssertionError(missing(candidates)));
    }

    /**
     * As {@link #executable}, but the calling test is skipped, not failed, when there is no browser.
     *
     * @param candidates the places where the browser may be, in the order they are looked at
     * @return the program
     */
    public static String executableOrSkip(List<String> candidates) {
        Optional<String> found = find(candidates);
        Assumptions.assumeTrue(found.isPresent(), () -> missing(candidates));
        return found.orElseThrow();
    }

    private static Optional<String> find(List<String> candidates) {
        return choose(onThisHost(candidates), candidate -> Files.isExecutable(Path.of(candidate)));
    }

    private static String missing(List<String> candidates) {
        return "no browser at " + candidates + ": the test needs one";
    }

    /** The candidates that are valid absolute local paths on the host file system (decided by {@link Path#isAbsolute()}). */
    static List<String> onThisHost(List<String> candidates) {
        Objects.requireNonNull(candidates, "candidates");
        return candidates.stream().filter(HeadlessBrowser::isAbsoluteLocalPath).toList();
    }

    /** The first candidate that can be run; a candidate that is not an absolute local path of this host is an error. */
    static Optional<String> choose(List<String> candidates, Predicate<String> executable) {
        for (String candidate : candidates) {
            if (!isAbsoluteLocalPath(candidate)) {
                throw new IllegalArgumentException("not an absolute local path: " + candidate);
            }
        }
        return candidates.stream().filter(executable).findFirst();
    }

    /**
     * Whether {@code candidate} is a clean absolute local path on the current file system using {@link Path#of} and {@link Path#isAbsolute()}: network shares, device paths, mixed or
     * duplicate separators, dot segments and reserved Windows device names are refused without looking for which separator the host has.
     */
    static boolean isAbsoluteLocalPath(String candidate) {
        if (candidate.isEmpty() || candidate.indexOf('\0') >= 0) {
            return false;
        }
        if (candidate.startsWith("\\\\") || candidate.startsWith("//") || candidate.startsWith("\\/") || candidate.startsWith("/\\")) {
            return false;
        }
        if (candidate.contains("/") && candidate.contains("\\")) {
            return false;
        }
        if (candidate.contains("//") || candidate.contains("\\\\") || candidate.endsWith("/") || candidate.endsWith("\\")) {
            return false;
        }
        Path parsed;
        try {
            parsed = Path.of(candidate);
        } catch (InvalidPathException invalid) {
            return false;
        }
        if (!parsed.isAbsolute() || parsed.getNameCount() == 0 || !parsed.toString().equals(candidate)) {
            return false;
        }
        for (Path segment : parsed) {
            if (!isSafeSegment(segment.toString())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSafeSegment(String name) {
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < ' ' || INVALID_SEGMENT_CHARS.indexOf(c) >= 0) {
                return false;
            }
        }
        return !FileNames.isReservedSegment(name);
    }

    /**
     * Runs the browser (no shell: the command is a list) with its output in {@code out} and {@code err}, and waits at most {@code timeout}. Whatever the outcome, every process of its
     * tree is stopped and waited for, then {@code profile} is removed. When a process group starter ({@code setsid} or {@code perl}) is executable on this host, the browser runs as the
     * leader of a new process group so that helpers whose parent ended are stopped too.
     *
     * @param command the program and its arguments
     * @param out the file of its standard output
     * @param err the file of its error output
     * @param profile the profile folder of the browser, removed when the run ends
     * @param timeout how long the program may run
     * @param endWait how long its processes are waited for when it ends
     * @throws IOException when the program cannot be started, or a process or the profile is left behind
     * @throws InterruptedException when interrupted; the processes are stopped first
     * @throws AssertionError when the program does not finish within {@code timeout}
     */
    public static void run(List<String> command, Path out, Path err, Path profile, Duration timeout, Duration endWait) throws IOException, InterruptedException {
        Predicate<String> executable = candidate -> Files.isExecutable(Path.of(candidate));
        if (findGroupStarter(executable).isPresent()) {
            run(inGroupOfItsOwn(command, executable), true, out, err, profile, timeout, endWait);
            return;
        }
        run(command, false, out, err, profile, timeout, endWait);
    }

    private static Optional<List<String>> findGroupStarter(Predicate<String> executable) {
        return GROUP_STARTERS.stream().filter(starter -> executable.test(starter.getFirst())).findFirst();
    }

    /**
     * The command that starts {@code command} as the first process of a new process group, whose id is then the id of that process: the first starter that can be run, followed by the
     * command. Neither starter makes a new process to run the command in when the process it is started as does not lead a group already, which no child of the JVM does.
     */
    static List<String> inGroupOfItsOwn(List<String> command, Predicate<String> executable) {
        List<String> started = new ArrayList<>(findGroupStarter(executable).orElseThrow(() -> new AssertionError("neither setsid nor perl at "
                + GROUP_STARTERS.stream().map(List::getFirst).toList() + ": the browser of the tests is started in a process group of its own, so that the processes it leaves "
                + "behind can be stopped")));
        started.addAll(command);
        return List.copyOf(started);
    }

    /**
     * Runs {@code started}; when {@code ownGroup} is true it starts its command as the first process of a process group of its own (see {@link #inGroupOfItsOwn}), and the group whose
     * id is the id of the started process is stopped after the tree.
     */
    static void run(List<String> started, boolean ownGroup, Path out, Path err, Path profile, Duration timeout, Duration endWait) throws IOException, InterruptedException {
        ProcessTree tree = ProcessTree.empty();
        long group = 0;
        Throwable failure = null;
        try {
            Process process = new ProcessBuilder(started).redirectOutput(out.toFile()).redirectError(err.toFile()).start();
            tree.add(process);
            group = ownGroup ? process.pid() : 0;
            long deadline = System.nanoTime() + timeout.toNanos();
            while (!process.waitFor(50, TimeUnit.MILLISECONDS)) {
                tree.look();
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("the browser did not finish within " + timeout.toSeconds() + " seconds");
                }
            }
            // The helpers of the browser outlive it for a moment and close the files of the profile; they may end on their own.
            for (ProcessHandle helper : tree.handles()) {
                if (ProcessTree.isLive(helper)) {
                    helper.onExit().completeOnTimeout(helper, endWait.toNanos(), TimeUnit.NANOSECONDS).join();
                }
            }
        } catch (IOException | InterruptedException | AssertionError thrown) {
            failure = thrown;
            throw thrown;
        } finally {
            IOException cleanUpFailure = null;
            if (group > 0) {
                try {
                    stopGroup(group, endWait);
                } catch (IOException e) {
                    cleanUpFailure = e;
                }
            }
            try {
                stopTree(tree, endWait);
            } catch (IOException e) {
                cleanUpFailure = recordCleanup(cleanUpFailure, e);
            }
            try {
                if (Files.exists(profile, LinkOption.NOFOLLOW_LINKS)) {
                    deleteTree(profile);
                }
            } catch (IOException e) {
                cleanUpFailure = recordCleanup(cleanUpFailure, e);
            }
            if (cleanUpFailure != null) {
                if (failure == null) {
                    throw cleanUpFailure;
                }
                failure.addSuppressed(cleanUpFailure);
            }
        }
    }

    /** Kills every process of the tree, and fails when one is still running after {@code wait}. */
    static void stopTree(ProcessTree tree, Duration wait) throws IOException {
        List<ProcessHandle> left = tree.end(Duration.ZERO, wait);
        if (!left.isEmpty()) {
            throw new IOException("processes of the browser were still alive " + wait.toSeconds() + " seconds after they were stopped: " + ProcessTree.describe(left));
        }
    }

    /**
     * Stops every process of the process group {@code group}: sends the kill signal to every process the group holds, and again after a moment while the group still holds one, until it
     * holds none or {@code wait} has passed. The group holds every process of the run that did not leave it, also one whose parent has ended and that no longer is a child of the run. A
     * process may start a child after it was listed and before the signal reached it; the child is in the group and the next signal reaches it, and a process that was stopped starts no
     * other, so the group empties. A process that has ended is left in the group until its new parent collects it, which the system does at once. Waiting is not interrupted: the group
     * is stopped also when the run was interrupted.
     */
    static void stopGroup(long group, Duration wait) throws IOException {
        boolean interrupted = false;
        long deadline = System.nanoTime() + wait.toNanos();
        try {
            while (Signals.groupHasProcesses(group)) {
                if (System.nanoTime() > deadline) {
                    throw new IOException("the process group " + group + " of the browser still held processes " + wait.toSeconds() + " seconds after it was first stopped");
                }
                Signals.killGroup(group);
                // A pause is skipped while the thread is interrupted, so the interruption is taken off first.
                interrupted |= Thread.interrupted();
                LockSupport.parkNanos(GROUP_POLL.toNanos());
                interrupted |= Thread.interrupted();
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Removes a folder of the browser and what it holds. A link (a symbolic link, or any other reparse point such as an NTFS junction, which the file system reports as "other") is
     * removed as a link: never followed, its target and its access list are left as they are. Where files have access lists, a browser may give its cache folders a list for its
     * sandboxed processes only, without the user; the owner of a file may still change its access list, so the owner takes full control back before it lists and deletes the folder.
     */
    static void deleteTree(Path path) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (PathGuards.isLinkOrReparse(attributes)) {
            Files.delete(path);
            return;
        }
        if (path.getFileSystem().supportedFileAttributeViews().contains("acl")) {
            AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            acl.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(acl.getOwner()).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
        }
        if (attributes.isDirectory()) {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                for (Path child : children) {
                    deleteTree(child);
                }
            }
        }
        Files.delete(path);
    }

    private static IOException recordCleanup(@Nullable IOException first, IOException next) {
        if (first == null) {
            return next;
        }
        first.addSuppressed(next);
        return first;
    }

    /**
     * The process group, read and signaled through {@code pgrep -g} and {@code pkill -g} of the system (the arguments are a list, no shell reads them). Used only where a process group
     * starter is there.
     */
    static final class Signals {

        private static final String PGREP = "/usr/bin/pgrep";
        private static final String PKILL = "/usr/bin/pkill";
        private static final int MATCHED = 0;
        private static final int NONE_MATCHED = 1;
        private static volatile @Nullable String groupFlag;

        private Signals() {
        }

        /** Sends the kill signal to every process of the group; a group that holds no process is left as it is. */
        static void killGroup(long group) throws IOException {
            String flag = resolveGroupFlag();
            call(List.of(PKILL, "-KILL", flag, idOf(group)));
        }

        /** Whether a live (non-zombie, non-dead) process is in the group. */
        static boolean groupHasProcesses(long group) throws IOException {
            List<Long> pids = listGroup(group);
            for (long pid : pids) {
                if (!ProcStat.isZombieOrDead(pid, true)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Probes whether the installed {@code pgrep}/{@code pkill} supports {@code -g} (procps-ng/BSD process group) or falls back to {@code -s} (BusyBox session ID, matching
         * {@code setsid} sessions where SID equals PGID).
         */
        private static String resolveGroupFlag() throws IOException {
            String cached = groupFlag;
            if (cached != null) {
                return cached;
            }
            requireTool(PGREP);
            ProcessResult probe = exec(List.of(PGREP, "-g", Long.toString(ProcessHandle.current().pid())));
            String flag = (probe.exit == MATCHED || probe.exit == NONE_MATCHED) && probe.errors.isBlank() ? "-g" : "-s";
            groupFlag = flag;
            return flag;
        }

        private static List<Long> listGroup(long group) throws IOException {
            String flag = resolveGroupFlag();
            List<String> command = List.of(PGREP, flag, idOf(group));
            requireTool(PGREP);
            ProcessResult result = exec(command);
            if (result.exit == NONE_MATCHED && result.errors.isBlank()) {
                return List.of();
            }
            if (result.exit == MATCHED) {
                List<Long> pids = new ArrayList<>();
                for (String line : result.lines) {
                    String trimmed = line.strip();
                    if (!trimmed.isEmpty()) {
                        pids.add(Long.parseLong(trimmed));
                    }
                }
                return pids;
            }
            throw new IOException(command + " failed with " + result.exit + ": " + result.errors.strip());
        }

        private static String idOf(long group) {
            if (group <= 1) {
                throw new IllegalArgumentException("not the id of a process group of the run: " + group);
            }
            return Long.toString(group);
        }

        private static void requireTool(String tool) throws IOException {
            if (!Files.isExecutable(Path.of(tool))) {
                throw new IOException("no " + tool + ": the process group of the browser cannot be stopped");
            }
        }

        /** Runs the tool and waits for it, also when interrupted; it may match a process or none, anything else fails. */
        private static void call(List<String> command) throws IOException {
            requireTool(command.getFirst());
            ProcessResult result = exec(command);
            if (result.exit == MATCHED || result.exit == NONE_MATCHED && result.errors.isBlank()) {
                return;
            }
            throw new IOException(command + " failed with " + result.exit + ": " + result.errors.strip());
        }

        private record ProcessResult(int exit, List<String> lines, String errors) {
        }

        private static ProcessResult exec(List<String> command) throws IOException {
            Process tool = new ProcessBuilder(command).redirectErrorStream(false).start();
            boolean interrupted = false;
            try {
                tool.getOutputStream().close();
                List<String> lines;
                String errors;
                try (BufferedReader output = tool.inputReader(StandardCharsets.UTF_8);
                        BufferedReader errorOutput = tool.errorReader(StandardCharsets.UTF_8)) {
                    // both are read at once: a tool that fills the one that nobody reads would never end
                    CompletableFuture<String> told = CompletableFuture.supplyAsync(() -> errorOutput.lines().collect(Collectors.joining("\n")));
                    lines = output.lines().toList();
                    errors = told.join();
                }
                while (true) {
                    try {
                        int exit = tool.waitFor();
                        return new ProcessResult(exit, lines, errors);
                    } catch (InterruptedException again) {
                        interrupted = true;
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
