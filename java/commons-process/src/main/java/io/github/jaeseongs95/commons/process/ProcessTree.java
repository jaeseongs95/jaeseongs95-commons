// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

/**
 * One process and every process found beneath it, and the ways to end such a tree. There are two: an instance keeps the tree of a process as it is listed over its life and ends it
 * with {@link #kill(Duration)}; the static {@link #end} ends a process and everything below it in one call while one process (and what is below it) keeps running.
 *
 * <h2>The kept tree ({@link #of}, {@link #aliveWithId})</h2>
 *
 * <p>A process is found through {@link ProcessHandle#descendants()}, a snapshot of the processes whose parent it is now. {@link #sample()} takes it for the root and for every process
 * found before that is still alive, and keeps the handles (a handle stays valid for the process it was taken for; a reused id is another process). Once a process has lost its parent,
 * it is not found through that parent on most systems, but what it starts later is found through the process itself. A process that lost its parent before a snapshot saw it is not
 * found at all: Java gives no process group or job object to a program it starts.
 *
 * <p>{@link #kill(Duration)} does not stop at one round: what is found is killed, then the tree is listed again (a process that was alive when the round began may have started another one
 * before it ended). This repeats until no process of the tree is alive, within the caller-provided grace duration.
 *
 * <p>A kill only begins the end of a process, and the operating system ends it a while later (tens of milliseconds for a JVM, measured on Windows 11 with JDK 25.0.5), holding its
 * working folder and its files until then. What looks at the process anew by its id takes an ending process for an ended one: {@link ProcessHandle#isAlive()} and
 * {@link ProcessHandle#of(long)} answer so within a millisecond of the kill. So does the wait of an {@link ProcessHandle#onExit()}, which the JDK starts on a thread of its own
 * a little after it is asked for, when that wait begins after the kill. A handle that was opened while the process ran waits for the real end: the {@link Process} object's own
 * (the JDK opened it when it started the process), and the wait of an {@link ProcessHandle#onExit()} that had begun before the kill. So the root that this process started is waited
 * for through its {@link Process}. The wait for every other process of the tree is asked for when the process is first found ({@code watch}), a listing or more before it can
 * be killed. A root that nobody here started counts as found by the first listing, which for a process an earlier run of this program left running is the kill's own. A process that is
 * first found by the listing of a kill is watched just before it is killed, and its wait may still begin after the kill: such a process can be taken
 * for ended a little early.
 *
 * <h2>The one-call end ({@link #end})</h2>
 *
 * <p>A process is told by its id and the time it started: an id is given to another process once its process has ended, and a process that started at another time is another process.
 *
 * <p>Why more than one look ({@code rounds}): a process may start another between the look that found it and the moment it is ended, and that one was not in the look. On
 * Windows a process whose parent ended still names that parent's id, so the next look finds it below the ended parent. On Linux and macOS such a process is given another parent
 * (init or a subreaper) as soon as its parent ends and is out of reach of every later look; there a later look finds only processes below one that still ran at that look (one a
 * round asked to end that had not ended within the round's wait).
 *
 * <p>Why not one look at every process ({@link ProcessHandle#allProcesses()}) and their parents: {@link ProcessHandle#parent()} is empty when the parent has ended, so such a tree
 * cannot reach the processes the next rounds are for. The children of a process are asked of it by its id instead ({@link ProcessHandle#children()}), which works for an ended process
 * as well. The JDK keeps only the children that started at or after the parent, which is not enough once the parent's id was given to a newer process: that one's children started
 * after the parent too. So the children of a parent whose id another process runs under now are kept only when they started before that process. And since a process makes
 * no process once it has ended, the children of a parent this class saw end are kept only when they started before that moment: the id may have been given to a process
 * that has itself ended since, leaving children of its own that name the same id, which no look at the process under the id now can tell apart.
 */
public final class ProcessTree {
    private static final System.Logger LOG = System.getLogger(ProcessTree.class.getName());

    /** Where the processes of {@link #end} are looked up: the operating system's, or another. */
    public interface Processes {
        /** The operating system's processes. */
        Processes SYSTEM = new Processes() {
            @Override
            public Stream<ProcessHandle> children(ProcessHandle parent) {
                return parent.children();
            }

            @Override
            public Optional<ProcessHandle> of(long pid) {
                return ProcessHandle.of(pid);
            }
        };

        /**
         * The processes whose parent is {@code parent}'s id and that started at or after it ({@link ProcessHandle#children()}); the parent may have ended.
         *
         * @param parent the parent process handle
         * @return a stream of direct child process handles
         */
        Stream<ProcessHandle> children(ProcessHandle parent);

        /**
         * The process that runs under {@code pid} now, if any ({@link ProcessHandle#of(long)}).
         *
         * @param pid the operating system process id
         * @return the handle of the process running under {@code pid}, or empty
         */
        Optional<ProcessHandle> of(long pid);
    }

    /** A process as {@link #end} tells it: its id and when it started. */
    private record Key(long pid, Instant start) {
    }

    /** The root as this process started it, whose own handle waits for its real end; null when the root is a process nobody here started. */
    private final @Nullable Process process;
    private final ProcessHandle root;
    /** The processes that a process has beneath it now: {@link ProcessHandle#descendants()}, or another listing given to the package-private constructor. */
    private final Function<ProcessHandle, Stream<ProcessHandle>> descendants;
    /** The processes found beneath the root so far: each by its handle, which tells a later process under the same id apart from the one that ended. */
    private final Set<ProcessHandle> seen = ConcurrentHashMap.newKeySet();
    /** The end of each process of the tree but a root with a {@link Process}, asked for when the process was first found: it completes when the process has ended. */
    private final Map<ProcessHandle, CompletableFuture<ProcessHandle>> ends = new ConcurrentHashMap<>();

    /** @param descendants lists the processes beneath one process, as {@link ProcessHandle#descendants()} does */
    ProcessTree(ProcessHandle root, Function<ProcessHandle, Stream<ProcessHandle>> descendants) {
        this(null, root, descendants);
    }

    private ProcessTree(@Nullable Process process, ProcessHandle root, Function<ProcessHandle, Stream<ProcessHandle>> descendants) {
        this.process = process;
        this.root = Objects.requireNonNull(root, "root");
        this.descendants = Objects.requireNonNull(descendants, "descendants");
    }

    /**
     * The tree of a process this process started.
     *
     * @param process the started child process
     * @return a process tree rooted at {@code process}
     * @throws NullPointerException when {@code process} is null
     */
    public static ProcessTree of(Process process) {
        Objects.requireNonNull(process, "process");
        return new ProcessTree(process, process.toHandle(), ProcessHandle::descendants);
    }

    /**
     * The tree of the process with this id, when one is alive: it may be a process that nobody here started.
     *
     * @param pid the operating system process id
     * @return a tree rooted at {@code pid}, or empty if no live process has that id
     */
    public static Optional<ProcessTree> aliveWithId(long pid) {
        return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).map(root -> new ProcessTree(root, ProcessHandle::descendants));
    }

    /**
     * The id of the root.
     *
     * @return the root process id
     */
    public long pid() {
        return root.pid();
    }

    /**
     * When the root started, as the system reports it; empty when the system gives none.
     *
     * @return the root process start instant, or empty if unavailable
     */
    public Optional<Instant> startedAt() {
        return root.info().startInstant();
    }

    /**
     * Lists the processes beneath the root now and keeps them; a process found for the first time is watched from then on, and so is a root that this process did not start (not when
     * the tree is made: the finder of a process an earlier run left running makes the tree before it has told that process from another that was given its id).
     */
    public void sample() {
        if (process == null) {
            watch(root);
        }
        List<ProcessHandle> roots = Stream.concat(Stream.of(root), seen.stream().filter(ProcessHandle::isAlive)).toList();
        // one that an earlier listing of this sample named is not listed again: that listing holds everything beneath it
        Set<ProcessHandle> listed = new HashSet<>();
        for (ProcessHandle each : roots) {
            if (!listed.contains(each)) {
                descendants.apply(each).forEach(handle -> {
                    listed.add(handle);
                    if (seen.add(handle)) {
                        watch(handle);
                    }
                });
            }
        }
    }

    /**
     * Whether the process with this id has been found beneath the root.
     *
     * @param pid the process id to check
     * @return {@code true} if a descendant with {@code pid} has been observed by {@link #sample()}
     */
    public boolean found(long pid) {
        return seen.stream().anyMatch(each -> each.pid() == pid);
    }

    /**
     * Asks the root and every process found beneath it to end, and does not wait. The tree is listed first: once the root is killed its own children are no longer found through it.
     * The root is asked first so that it starts no new process meanwhile.
     */
    public void requestKill() {
        sample();
        askToEnd(alive(), false);
    }

    /**
     * Kills the root and what is beneath it until no process of the tree is alive, and waits for them to be gone, for at most {@code grace}.
     *
     * @param grace maximum time to wait for the killed processes to exit; must not be negative
     * @return whether no process of the tree was alive at the end
     * @throws NullPointerException when {@code grace} is null
     * @throws IllegalArgumentException when {@code grace} is negative
     */
    public boolean kill(Duration grace) {
        return kill(grace, UnaryOperator.identity());
    }

    /**
     * As {@link #kill(Duration)}, and the time that is left of {@code grace} is taken through {@code cap} each time it is looked at: a stopping program gives the time that is left of its
     * deadline here, so that the wait of the kill does not go past it. The time given to {@code cap} is what the grace has left; what it answers is what may be waited. Only the wait
     * is tied to the time: every process that is found alive is asked to end, whatever time is left, and when none is left the kill answers false without having seen them end.
     *
     * @param grace maximum time to wait for the killed processes to exit; must not be negative
     * @param cap operator that bounds each wait duration (for example {@link StopDeadline#limit(Duration)})
     * @return whether no process of the tree was alive at the end
     * @throws NullPointerException when {@code grace}, {@code cap}, or the value returned by {@code cap} is null
     * @throws IllegalArgumentException when {@code grace} is negative
     */
    public boolean kill(Duration grace, UnaryOperator<Duration> cap) {
        Objects.requireNonNull(grace, "grace");
        if (grace.isNegative()) {
            throw new IllegalArgumentException("Kill grace is not negative: " + grace);
        }
        Objects.requireNonNull(cap, "cap");
        long started = System.nanoTime();
        long graceNanos = TimeUnit.NANOSECONDS.convert(grace);
        long deadline = started + graceNanos;
        boolean warnedSelf = false;
        while (true) {
            sample();
            List<ProcessHandle> found = alive();
            warnedSelf = askToEnd(found, warnedSelf);
            List<ProcessHandle> notEnded = notEnded();
            if (found.isEmpty() && notEnded.isEmpty()) {
                ends.values().removeIf(CompletableFuture::isDone);
                return true;
            }
            boolean waitable = (process != null && process.isAlive()) || !notEnded.isEmpty()
                    || found.stream().anyMatch(each -> !each.equals(ProcessHandle.current()));
            if (!waitable) {
                return false;
            }
            Duration remaining = Duration.ofNanos(Math.max(0, deadline - System.nanoTime()));
            long left = TimeUnit.NANOSECONDS.convert(Objects.requireNonNull(cap.apply(remaining), "cap returned null"));
            if (left <= 0) {
                Duration waited = Duration.ofNanos(System.nanoTime() - started);
                Stream.concat(found.stream(), notEnded.stream()).distinct().forEach(each -> LOG.log(System.Logger.Level.WARNING,
                        "The process {0} of a killed tree was asked to end and was still alive {1} after the kill began; it is not waited for any longer.",
                        String.valueOf(each.pid()), waited));
                return false;
            }
            // the processes that were asked to end may have started another one before they ended: list again at once, before the wait, and end what is found, so that the wait is for
            // processes that were all asked to end (one that was only found would otherwise be waited for until the grace is over, alive)
            sample();
            List<ProcessHandle> afterResample = alive();
            warnedSelf = askToEnd(afterResample, warnedSelf);
            boolean rootAlive = process != null && process.isAlive();
            CompletableFuture<?>[] waits = ends.values().stream().filter(end -> !end.isDone()).toArray(CompletableFuture<?>[]::new);
            if (!rootAlive && waits.length == 0) {
                if (afterResample.isEmpty()) {
                    ends.values().removeIf(CompletableFuture::isDone);
                    return true;
                }
                if (afterResample.stream().allMatch(ProcessHandle.current()::equals)) {
                    return false;
                }
                continue;
            }
            long until = System.nanoTime() + left;
            if (rootAlive) {
                awaitRoot(left);
            }
            if (waits.length > 0) {
                CompletableFuture.allOf(waits).completeOnTimeout(null, Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS).join();
            }
        }
    }

    /**
     * The root, then the processes found beneath it, that are alive now. The root that this process started is alive by its own handle until it has ended; another process is alive
     * by its id, which it is not once it was asked to end (see the class): its end is waited for through {@link #ends}.
     */
    private List<ProcessHandle> alive() {
        Stream<ProcessHandle> rootAlive = Stream.of(root).filter(each -> process != null ? process.isAlive() : each.isAlive());
        return Stream.concat(rootAlive, seen.stream().filter(ProcessHandle::isAlive)).toList();
    }

    /** The processes whose end was asked for and has not come. */
    private List<ProcessHandle> notEnded() {
        return ends.entrySet().stream().filter(entry -> !entry.getValue().isDone()).map(Map.Entry::getKey).toList();
    }

    /** Asks for the end of a process, once: the earlier, the more surely its wait has begun before the process is killed (see the class). */
    private void watch(ProcessHandle each) {
        if (each.equals(ProcessHandle.current())) {
            return; // the JDK refuses to wait for the end of the process it runs in
        }
        ends.computeIfAbsent(each, ProcessHandle::onExit);
    }

    /** Kills each process, the root that this process started through its own handle; a process first found just now is watched before it is killed. */
    private boolean askToEnd(List<ProcessHandle> doomed, boolean warnedSelf) {
        boolean warned = warnedSelf;
        for (ProcessHandle each : doomed) {
            if (process != null && each == root) {
                process.destroyForcibly();
            } else if (each.equals(ProcessHandle.current())) {
                // a process found beneath the root can be this process itself (a root that an earlier run left running may have started it): the JDK refuses to
                // destroy the process it runs in, and the kill goes on with the others
                if (!warned) {
                    LOG.log(System.Logger.Level.WARNING, "The process {0} of a killed tree is this process itself; it is not killed.", String.valueOf(each.pid()));
                    warned = true;
                }
            } else {
                watch(each);
                each.destroyForcibly();
            }
        }
        return warned;
    }

    /**
     * Waits for the root that this process started to end, through its own handle, for at most {@code nanos}; an interrupt does not cut the wait short: it is remembered and the
     * thread's interrupt flag is set again when the wait is over.
     */
    private void awaitRoot(long nanos) {
        if (process == null) {
            return;
        }
        long until = System.nanoTime() + nanos;
        boolean interrupted = false;
        try {
            while (process.isAlive()) {
                long rest = until - System.nanoTime();
                if (rest <= 0) {
                    break;
                }
                try {
                    process.waitFor(rest, TimeUnit.NANOSECONDS);
                } catch (InterruptedException interruption) {
                    LOG.log(System.Logger.Level.DEBUG, "Interrupted while waiting for the root process " + root.pid() + " to end; continuing the wait.", interruption);
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Ends {@code root} and every process below it, except the process {@code spared} gives at each look and what is below that one, until a look finds nothing to end or
     * {@code rounds} looks were made. Each round waits up to {@code wait} for the processes it ended to be gone.
     *
     * @param root the root process of the tree to terminate
     * @param spared supplies an optional process (and its subtree) to spare on each round
     * @param processes where the processes are looked up ({@link Processes#SYSTEM})
     * @param clock the machine's clock, which the start times of processes are on: when a process that is ended was seen to end
     * @param wait maximum wait per round for terminated processes to exit; must not be negative
     * @param rounds the maximum number of rounds; must be at least 1
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code wait} is negative or {@code rounds} is less than 1
     */
    public static void end(ProcessHandle root, Supplier<Optional<ProcessHandle>> spared, Processes processes, Clock clock, Duration wait, int rounds) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(spared, "spared");
        Objects.requireNonNull(processes, "processes");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(wait, "wait");
        if (wait.isNegative()) {
            throw new IllegalArgumentException("The wait per round is not negative: " + wait);
        }
        if (rounds < 1) {
            throw new IllegalArgumentException("At least one round is required: " + rounds);
        }
        Map<Key, ProcessHandle> tree = new LinkedHashMap<>();
        // When each process this method ended was seen to have ended (the machine's clock, as the start times are): nothing that started after that is its child.
        Map<Key, Instant> endedAt = new ConcurrentHashMap<>();
        // A process whose start the operating system does not tell is taken as started at the earliest time: its children are then all the processes that name it.
        tree.put(new Key(root.pid(), startOf(root).orElse(Instant.MIN)), root);
        // The end asked of each process this method ended, from the round that ended it: on Windows a process is not alive (its exit code is set) before it is gone and has let go
        // of its files, so a process ended in one round and not gone within that round's wait is waited for by the next rounds as well, not taken as gone.
        Map<Key, CompletableFuture<ProcessHandle>> asked = new HashMap<>();
        for (int round = 0; round < rounds; round++) {
            Set<Key> kept = spared.get().flatMap(one -> startOf(one).map(start -> new Key(one.pid(), start))).map(Set::of).orElse(Set.of());
            gather(tree, kept, endedAt, processes);
            List<Map.Entry<Key, ProcessHandle>> runningEntries = tree.entrySet().stream().filter(entry -> !kept.contains(entry.getKey()))
                    .filter(entry -> entry.getValue().isAlive() || Optional.ofNullable(asked.get(entry.getKey())).map(exit -> !exit.isDone()).orElse(false))
                    .map(entry -> Map.entry(entry.getKey(), entry.getValue())).toList();
            if (runningEntries.isEmpty()) {
                return;
            }
            List<ProcessHandle> running = runningEntries.stream().map(Map.Entry::getValue).toList();
            // Their ends are asked for before they are ended: on Windows an end asked for afterward is told as soon as the exit code is set, before the operating system has
            // finished ending the process and let go of its files; one asked for before waits for that.
            List<CompletableFuture<ProcessHandle>> exits = runningEntries.stream().map(entry -> asked.computeIfAbsent(entry.getKey(),
                    key -> entry.getValue().onExit().whenComplete((_, _) -> endedAt.putIfAbsent(key, clock.instant())))).toList();
            running.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
            // Gone or not, the next round looks again: what one of them started in its last instant is found only below it.
            if (!awaitEnd(running, exits, wait)) {
                return;
            }
        }
    }

    /** Adds to {@code tree} every process below one of its processes, except {@code kept} and what is below it. */
    private static void gather(Map<Key, ProcessHandle> tree, Set<Key> kept, Map<Key, Instant> endedAt, Processes processes) {
        Deque<Map.Entry<Key, ProcessHandle>> parents = new ArrayDeque<>(tree.entrySet().stream().map(entry -> Map.entry(entry.getKey(), entry.getValue())).toList());
        while (!parents.isEmpty()) {
            Map.Entry<Key, ProcessHandle> parent = parents.pop();
            if (kept.contains(parent.getKey())) {
                continue;
            }
            for (Map.Entry<Key, ProcessHandle> child : childrenOf(parent.getKey(), parent.getValue(), endedAt.get(parent.getKey()), processes)) {
                if (kept.contains(child.getKey())) {
                    continue;
                }
                if (tree.putIfAbsent(child.getKey(), child.getValue()) == null) {
                    parents.push(child);
                }
            }
        }
    }

    /**
     * The children of the process {@code parent}, which may have ended: the processes that name its id and started at or after it, before it was seen to end ({@code ended}, null while it was not),
     * and before the process that runs under its id now when that is another one. That process is looked at before and after the children are, so that one that took the id
     * while they were looked at counts as well.
     */
    private static List<Map.Entry<Key, ProcessHandle>> childrenOf(Key parent, ProcessHandle handle, @Nullable Instant ended, Processes processes) {
        Optional<Instant> before = newerUnder(parent, processes);
        List<ProcessHandle> children = processes.children(handle).toList();
        Optional<Instant> after = newerUnder(parent, processes);
        Optional<Instant> limit = Stream.concat(Stream.of(before, after).flatMap(Optional::stream), Stream.ofNullable(ended)).min(Instant::compareTo);
        List<Map.Entry<Key, ProcessHandle>> found = new ArrayList<>();
        for (ProcessHandle child : children) {
            // A child whose start is not told cannot be placed: it is left alone rather than taken for this parent's.
            startOf(child).filter(start -> !start.isBefore(parent.start()) && limit.map(start::isBefore).orElse(true))
                    .ifPresent(start -> found.add(Map.entry(new Key(child.pid(), start), child)));
        }
        return found;
    }

    /** When the process that runs under {@code parent}'s id now started, when it is not {@code parent} (the id was given to a newer process). */
    private static Optional<Instant> newerUnder(Key parent, Processes processes) {
        return processes.of(parent.pid()).flatMap(ProcessTree::startOf).filter(start -> !start.equals(parent.start()));
    }

    private static Optional<Instant> startOf(ProcessHandle process) {
        return process.info().startInstant();
    }

    /** Waits up to {@code wait} for the processes of {@code ended} to be gone; false when the wait was interrupted (nothing more is done then). */
    private static boolean awaitEnd(List<ProcessHandle> ended, List<CompletableFuture<ProcessHandle>> exits, Duration wait) {
        long waitEnd = System.nanoTime() + TimeUnit.NANOSECONDS.convert(wait);
        for (int index = 0; index < ended.size(); index++) {
            ProcessHandle handle = ended.get(index);
            try {
                exits.get(index).get(Math.max(0, waitEnd - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            } catch (ExecutionException | TimeoutException notYet) {
                // Boundary (operating system): a process that has not ended yet is found again by the next round.
                LOG.log(System.Logger.Level.DEBUG, "Process {0} has not ended yet ({1})", Long.toString(handle.pid()), notYet.getClass().getSimpleName());
            }
        }
        return true;
    }
}
