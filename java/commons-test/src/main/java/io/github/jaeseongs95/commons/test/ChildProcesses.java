// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import io.github.jaeseongs95.commons.process.ProcessTree;
import org.jspecify.annotations.Nullable;

/**
 * The processes that a test started, with what they started themselves. Closing it ends every one of them and waits until it is gone, and fails the test with the id and the
 * command of one that still runs. A test holds it in a try-with-resources block, or closes it after each test, so that it is closed before the temporary folder of the test is
 * deleted.
 *
 * <p>Where the system hands the child of an ended process to another one, such a child can only be found while its parent runs. So the descendants of the tracked processes are
 * read again and again while they run.
 */
public final class ChildProcesses implements AutoCloseable {
    private static final long SAMPLE_MILLIS = 50;

    private final Duration limit;
    private final Object lock = new Object();
    /** The tree of the processes of the test; made with the first {@link Process}. */
    private @Nullable ProcessTree tree;
    /** Every process known of, in the order it was seen. */
    private final Set<ProcessHandle> handles = new LinkedHashSet<>();
    private final Map<Long, List<String>> commands = new HashMap<>();
    private @Nullable ScheduledExecutorService sampler;

    /**
     * Creates an empty set of processes.
     *
     * @param limit how long {@link #close()} waits for the processes to end, and {@link #release(Path...)} for a file to be let go
     */
    public ChildProcesses(Duration limit) {
        this.limit = Objects.requireNonNull(limit, "limit");
    }

    /**
     * For a program whose children are meant to go on after it, as a client that starts a resident program: nothing when it has ended, and everything it started as well when it
     * still runs.
     *
     * @param process the program
     * @param limit how long to wait for the processes to end
     */
    public static void endIfRunning(Process process, Duration limit) {
        if (process.isAlive()) {
            try (ChildProcesses hung = new ChildProcesses(limit)) {
                hung.track(process);
            }
        }
    }

    /**
     * Starts the process of {@code builder} and ends it with this.
     *
     * @param builder what to start
     * @return the started process
     * @throws IOException if starting fails
     */
    public Process start(ProcessBuilder builder) throws IOException {
        Process process = builder.start();
        synchronized (lock) {
            commands.put(process.pid(), List.copyOf(builder.command()));
        }
        return track(process);
    }

    /**
     * Ends a process that the test started in another way with this.
     *
     * @param <P> the kind of process
     * @param process the process
     * @return {@code process}
     */
    public <P extends Process> P track(P process) {
        synchronized (lock) {
            if (tree == null) {
                ProcessTree made = ProcessTree.of(process);
                handles.forEach(made::add);
                tree = made;
            }
            add(process.toHandle());
        }
        sample();
        return process;
    }

    /**
     * Ends a process that the test knows of, such as one that wrote its id into a file, with this.
     *
     * @param handle the process
     */
    public void track(ProcessHandle handle) {
        synchronized (lock) {
            add(handle);
        }
        sample();
    }

    /**
     * As {@link #track(ProcessHandle)} for the process of an id; a process that has ended already needs nothing.
     *
     * @param pid process id
     */
    public void track(long pid) {
        ProcessHandle.of(pid).ifPresent(this::track);
    }

    private void add(ProcessHandle handle) {
        if (handles.add(handle) && tree != null) {
            tree.add(handle);
        }
    }

    /** Starts the readings with the first process; a test may track one from a thread of its own. */
    private synchronized void sample() {
        if (sampler == null) {
            sampler = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("child-processes").factory());
            sampler.scheduleWithFixedDelay(this::look, 0, SAMPLE_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    private void look() {
        synchronized (lock) {
            for (ProcessHandle handle : List.copyOf(handles)) {
                if (handle.isAlive()) {
                    handle.descendants().filter(child -> child.pid() != ProcessHandle.current().pid()).forEach(this::add);
                }
            }
        }
    }

    /**
     * Ends the processes and then deletes the files and folders, trying again while something is still held: where an open file cannot be deleted, that is how a test sees that an
     * ended process has let it go. A link is deleted, not followed.
     *
     * @param paths files and folders to delete
     * @throws IOException if reading or deleting fails for another reason than being held
     * @throws InterruptedException if interrupted while waiting
     * @throws AssertionError if something is still held after the limit
     */
    public void release(Path... paths) throws IOException, InterruptedException {
        close();
        for (Path path : paths) {
            AtomicReference<@Nullable IOException> refused = new AtomicReference<>();
            if (!Awaiting.within(() -> {
                try {
                    delete(path);
                    return true;
                } catch (NoSuchFileException gone) {
                    return true;
                } catch (IOException held) {
                    refused.set(held);
                    return false;
                }
            }, limit)) {
                throw new AssertionError("still cannot be deleted: " + path, refused.get());
            }
        }
    }

    private static void delete(Path path) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isDirectory() && !attributes.isOther()) {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                for (Path child : children) {
                    delete(child);
                }
            }
        }
        Files.delete(path);
    }

    /**
     * Ends every process and waits until it is gone.
     *
     * @throws AssertionError if a process still runs
     */
    @Override
    public synchronized void close() {
        if (sampler != null) {
            sampler.close();
            sampler = null;
        }
        List<ProcessHandle> left;
        synchronized (lock) {
            left = tree == null ? endWithoutTree() : tree.end(Duration.ZERO, limit);
            tree = null;
            handles.clear();
        }
        if (!left.isEmpty()) {
            throw new AssertionError("processes of the test are still running:\n" + left.stream().map(this::describe).collect(Collectors.joining("\n")));
        }
    }

    /** Only handles were tracked, no {@link Process} a tree is made of: kill each with what is below it. */
    private List<ProcessHandle> endWithoutTree() {
        List<ProcessHandle> found = new ArrayList<>();
        for (ProcessHandle handle : handles) {
            handle.descendants().filter(child -> child.pid() != ProcessHandle.current().pid()).forEach(found::add);
            found.add(handle);
        }
        found.forEach(ProcessHandle::destroyForcibly);
        long deadline = System.nanoTime() + limit.toNanos();
        List<ProcessHandle> left = new ArrayList<>();
        boolean interrupted = false;
        for (ProcessHandle handle : found) {
            try {
                handle.onExit().get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (TimeoutException running) {
                left.add(handle);
            } catch (InterruptedException stop) {
                interrupted = true;
                if (handle.isAlive()) {
                    left.add(handle);
                }
            } catch (ExecutionException unwatched) {
                throw new IllegalStateException("the end of a process could not be watched", unwatched);
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        return left;
    }

    /** The id of the process, its program, its command line where the host tells it, and the command the test started it with. */
    private String describe(ProcessHandle process) {
        StringBuilder text = new StringBuilder("pid " + process.pid() + " " + process.info().command().orElse("(unknown program)"));
        process.info().commandLine().or(() -> Optional.ofNullable(commandLineOfJvm(process.pid())))
                .ifPresent(line -> text.append(", command line: ").append(line));
        List<String> command = commands.get(process.pid());
        if (command != null) {
            text.append(", started as ").append(command);
        }
        return text.toString();
    }

    /** What the JDK's {@code jcmd} tells of a running JVM, for hosts that give no command line; null for another program. */
    private @Nullable String commandLineOfJvm(long pid) {
        try {
            Path out = Files.createTempFile("jcmd-", ".txt");
            try (ChildProcesses jcmd = new ChildProcesses(limit)) {
                Process asked = jcmd.start(new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "jcmd").toString(), Long.toString(pid), "VM.command_line")
                        .redirectErrorStream(true).redirectOutput(out.toFile()));
                if (!asked.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS) || asked.exitValue() != 0) {
                    return null;
                }
                String told = Files.readString(out, Charset.forName(System.getProperty("native.encoding"))).lines()
                        .filter(line -> line.startsWith("jvm_args:") || line.startsWith("java_command:")).collect(Collectors.joining("; "));
                return told.isEmpty() ? null : told;
            } finally {
                Files.deleteIfExists(out);
            }
        } catch (IOException unknown) {
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
