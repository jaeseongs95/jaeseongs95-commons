// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

/**
 * Processes and what they started, and the one way to end them: list the tree, ask the processes to end, kill the ones that do not, wait, and list what each ended process had
 * started, until a round finds no new one. Not safe for use by several threads at once.
 *
 * <p>A process is found through {@link ProcessHandle#descendants()}. A child may be started after the tree was listed and before its parent is killed. Where a child keeps the id
 * of its parent after the parent has ended (Windows), listing the ended parent finds it. Where the system hands such a child to another process (Linux, macOS), it is no child of
 * anything known any more: what a parent starts in that last moment is not found there, nor is what a process started whose parent ended before the tree was listed. Java gives no
 * process group or job object to a program it starts.
 *
 * <p>The system gives the id of an ended process to a new one. So a child counts only when it started within the lifetime of its parent, and before the process that has the
 * parent's id now when that is another one. A child whose start the system does not tell cannot be placed and is left alone. Where the system does not tell the start of a parent,
 * its children are taken only when this program started it ({@link #add(Process)}) and it is still running; those of any other are left alone.
 *
 * <p>The current process and its ancestors are never asked to end. One that is added, and the current process where a listing finds it, is in the result of {@link #end}, as a
 * process of the tree that is still running; nothing is listed beneath the one that was added, which would give the other processes of the program that runs this one.
 *
 * <p>A process that ended but was not collected by its parent (a zombie) counts as ended ({@link ProcStat}). A kill only begins the end of a process and the operating system ends
 * it a while later, holding its working folder and files until then; so the wait for a process is asked for when it is first listed, and a process that this program started is
 * waited for through its {@link Process}.
 */
public final class ProcessTree {

    /** A tree that still starts processes after this many rounds of killing is given up. */
    private static final int ROUNDS = 100;
    /** How often a wait looks whether the awaited process has become a zombie. */
    private static final long ZOMBIE_LOOK_NANOS = TimeUnit.MILLISECONDS.toNanos(50);

    private final Supplier<Instant> clock;
    private final Set<Long> protectedPids;
    private final Function<Long, Optional<ProcessHandle>> lookup;
    /** The processes of the tree in the order they were added, each with the moment it was seen to end; null until its end is watched. */
    private final Map<ProcessHandle, @Nullable CompletableFuture<Instant>> ends = new LinkedHashMap<>();
    private final Map<ProcessHandle, Optional<Instant>> starts = new HashMap<>();
    /** The processes that this program started itself, which can be waited for until they are gone with their handles. */
    private final Map<ProcessHandle, Process> started = new LinkedHashMap<>();
    /** Protected processes that are part of the tree: they are reported, never ended. */
    private final Set<ProcessHandle> kept = new LinkedHashSet<>();
    private @Nullable ProcessHandle root;
    private Supplier<Optional<ProcessHandle>> spared = Optional::empty;

    /** The clock is read when a process is seen to end, by the thread that sees it; {@code lookup} is {@link ProcessHandle#of}. */
    ProcessTree(Supplier<Instant> clock, Set<Long> protectedPids, Function<Long, Optional<ProcessHandle>> lookup) {
        this.clock = clock;
        Set<Long> never = new HashSet<>(protectedPids);
        never.add(ProcessHandle.current().pid());
        this.protectedPids = Set.copyOf(never);
        this.lookup = lookup;
    }

    ProcessTree(Supplier<Instant> clock, Set<Long> protectedPids) {
        this(clock, protectedPids, ProcessHandle::of);
    }

    /**
     * An empty tree; the first process that is added is its root.
     *
     * @return a new tree
     */
    public static ProcessTree empty() {
        return new ProcessTree(Instant::now, currentAndAncestors());
    }

    /**
     * The tree of a process that this program started.
     *
     * @param process the started process
     * @return a tree rooted at {@code process}
     * @throws NullPointerException when {@code process} is null
     */
    public static ProcessTree of(Process process) {
        ProcessTree tree = empty();
        tree.add(process);
        return tree;
    }

    /**
     * The tree of the process with this id, when one is alive; it may be a process that nobody here started. Its end is not waited for until the tree is listed, so a tree that is
     * made and dropped (a process that turns out to be another's) leaves nothing waiting.
     *
     * @param pid the operating system process id
     * @return a tree rooted at {@code pid}, or empty if no live process has that id
     */
    public static Optional<ProcessTree> aliveWithId(long pid) {
        return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).map(handle -> {
            ProcessTree tree = empty();
            tree.addUnwatched(handle);
            return tree;
        });
    }

    /** The current process and every live ancestor of it. */
    static Set<Long> currentAndAncestors() {
        Set<Long> pids = new HashSet<>();
        Optional<ProcessHandle> current = Optional.of(ProcessHandle.current());
        while (current.isPresent() && pids.add(current.orElseThrow().pid())) {
            current = current.orElseThrow().parent();
        }
        return Set.copyOf(pids);
    }

    /**
     * Spares a process: {@code spared} is asked at each listing and each round of a kill, and the process it gives and everything beneath it is never asked to end, nor listed into
     * the tree. A process that is the root is spared with the whole tree.
     *
     * @param spared gives the process to spare now, if any
     * @return this tree
     * @throws NullPointerException when {@code spared} is null
     */
    public ProcessTree spare(Supplier<Optional<ProcessHandle>> spared) {
        this.spared = Objects.requireNonNull(spared, "spared");
        return this;
    }

    /**
     * Adds a process that this program started (once), which can then be waited for until it is gone with its own handle.
     *
     * @param process the process
     * @throws NullPointerException when {@code process} is null
     */
    public void add(Process process) {
        ProcessHandle handle = process.toHandle();
        if (!protectedPids.contains(handle.pid())) {
            started.put(handle, process);
        }
        add(handle);
    }

    /**
     * Adds a process (once), records its start while it is known, and starts watching for its end. The current process and its ancestors are only noted, never ended.
     *
     * @param handle the process
     * @throws NullPointerException when {@code handle} is null
     */
    public void add(ProcessHandle handle) {
        addUnwatched(handle);
        if (ends.containsKey(handle)) {
            watch(handle);
        }
    }

    /** Adds a process without watching for its end until the tree is listed or ended. */
    void addUnwatched(ProcessHandle handle) {
        Objects.requireNonNull(handle, "handle");
        if (root == null) {
            root = handle;
        }
        if (protectedPids.contains(handle.pid())) {
            kept.add(handle);
        } else if (!ends.containsKey(handle)) {
            starts.put(handle, handle.info().startInstant());
            ends.put(handle, null);
        }
    }

    /** The end of a process of the tree, asked for once: the earlier, the more surely its wait has begun before the process is killed. */
    private CompletableFuture<Instant> watch(ProcessHandle handle) {
        CompletableFuture<Instant> end = ends.get(handle);
        if (end == null) {
            end = handle.onExit().thenApply(_ -> clock.get());
            ends.put(handle, end);
        }
        return end;
    }

    /**
     * The processes of the tree, in the order they were added. The protected ones are not among them.
     *
     * @return an unmodifiable copy
     */
    public List<ProcessHandle> handles() {
        return List.copyOf(ends.keySet());
    }

    /**
     * The id of the root.
     *
     * @return the root process id
     * @throws IllegalStateException when the tree is empty
     */
    public long pid() {
        return rootHandle().pid();
    }

    /**
     * When the root started, as the system reports it.
     *
     * @return the start, or empty when the system gives none
     * @throws IllegalStateException when the tree is empty
     */
    public Optional<Instant> startedAt() {
        return rootHandle().info().startInstant();
    }

    private ProcessHandle rootHandle() {
        if (root == null) {
            throw new IllegalStateException("The tree is empty");
        }
        return root;
    }

    /**
     * Whether the process with this id has been found beneath the root.
     *
     * @param pid the process id
     * @return whether a listing or an addition has put it in the tree
     */
    public boolean found(long pid) {
        return ends.keySet().stream().anyMatch(each -> !each.equals(root) && each.pid() == pid);
    }

    /** Adds what the running processes of the tree have started by now, and starts watching for the ends of all of them. */
    public void look() {
        handles().forEach(this::watch);
        Optional<ProcessHandle> spare = spared.get();
        Set<ProcessHandle> seen = new HashSet<>();
        List<ProcessHandle> members = new ArrayList<>(handles());
        for (ProcessHandle member : members) {
            // what a process above has listed is not asked again: each question reads every process of the system
            if (!seen.contains(member) && !isSpared(member, spare) && isLive(member)) {
                adopt(member, null, spare, seen);
            }
        }
    }

    /**
     * Lists the tree and asks every process of it to end by force, without waiting. The root is asked first so that it starts no new process meanwhile.
     */
    public void requestKill() {
        look();
        Optional<ProcessHandle> spare = spared.get();
        handles().stream().filter(member -> !isSpared(member, spare)).forEach(this::destroyForcibly);
    }

    /** Adds the descendants of {@code owner} that are its own, and notes every listed one in {@code seen}. */
    private List<ProcessHandle> adopt(ProcessHandle owner, @Nullable Instant ended, Optional<ProcessHandle> spare, Set<ProcessHandle> seen) {
        Optional<Instant> ownerStart = starts.containsKey(owner) ? starts.get(owner) : owner.info().startInstant();
        Instant since;
        if (ownerStart != null && ownerStart.isPresent()) {
            since = ownerStart.orElseThrow();
        } else if (isRunningChild(owner)) {
            // a process of this program that is still running holds its id: what names it is its own
            since = Instant.MIN;
        } else {
            return List.of();
        }
        // the id may be given again while the descendants are listed, so its holder is asked for before and after
        Optional<Instant> before = startOfAnother(owner.pid(), since);
        List<ProcessHandle> listed = owner.descendants().toList();
        Optional<Instant> newer = Stream.concat(before.stream(), startOfAnother(owner.pid(), since).stream()).min(Instant::compareTo);
        List<ProcessHandle> added = new ArrayList<>();
        listed.forEach(child -> {
            seen.add(child);
            if (child.pid() == ProcessHandle.current().pid()) {
                kept.add(child);
            } else if (!ends.containsKey(child) && isOwn(owner, since, ended, newer, spare, child)) {
                add(child);
                added.add(child);
            }
        });
        return added;
    }

    private boolean isRunningChild(ProcessHandle owner) {
        Process process = started.get(owner);
        return process != null && process.isAlive();
    }

    /** The start of the process that has {@code pid} now, when that is not the one that started at {@code since}: what it starts is not the owner's. */
    private Optional<Instant> startOfAnother(long pid, Instant since) {
        return lookup.apply(pid).flatMap(holder -> holder.info().startInstant()).filter(start -> !start.equals(since));
    }

    /**
     * Whether {@code candidate} is neither protected nor spared, started within {@code [ownerStart, ownerEnd]} (or at or after {@code ownerStart} when {@code ownerEnd} is null)
     * and before {@code newer}, and has no live ancestor below the owner that is protected, spared or older than the owner.
     */
    private boolean isOwn(ProcessHandle owner, Instant ownerStart, @Nullable Instant ownerEnd, Optional<Instant> newer, Optional<ProcessHandle> spare, ProcessHandle candidate) {
        if (protectedPids.contains(candidate.pid()) || isSpared(candidate, spare)) {
            return false;
        }
        Optional<Instant> start = candidate.info().startInstant();
        if (start.isEmpty() || start.orElseThrow().isBefore(ownerStart)
                || ownerEnd != null && start.orElseThrow().isAfter(ownerEnd)
                || newer.isPresent() && !start.orElseThrow().isBefore(newer.orElseThrow())) {
            return false;
        }
        Set<Long> seen = new HashSet<>();
        seen.add(candidate.pid());
        Optional<ProcessHandle> ancestor = candidate.parent();
        while (ancestor.isPresent()) {
            ProcessHandle current = ancestor.orElseThrow();
            if (isSpared(current, spare)) {
                return false;
            }
            if (current.pid() == owner.pid()) {
                return true;
            }
            if (!seen.add(current.pid()) || protectedPids.contains(current.pid())
                    || current.info().startInstant().filter(before -> before.isBefore(ownerStart)).isPresent()) {
                return false;
            }
            ancestor = current.parent();
        }
        return true;
    }

    private static boolean isSpared(ProcessHandle process, Optional<ProcessHandle> spare) {
        return spare.filter(process::equals).isPresent();
    }

    /**
     * Ends the tree: lists it, asks every process to end and gives them {@code grace} together, lists it again, then kills what is left, and what each killed process had started,
     * until a round finds nothing new; processes that did not end in a round in which nothing new was found are waited for through one more round. An interrupt ends the grace at
     * once and stays set; the waits after a kill are not cut short.
     *
     * @param grace the time given to the processes to end by themselves; zero to kill without asking
     * @param wait how long each round of the kill waits for the processes it killed
     * @return the processes that are still running: those that did not end in time, the last found ones of a tree that never stops starting processes, and the protected ones
     * @throws NullPointerException when {@code grace} or {@code wait} is null
     * @throws IllegalArgumentException when {@code grace} or {@code wait} is negative
     */
    public List<ProcessHandle> end(Duration grace, Duration wait) {
        return end(grace, wait, UnaryOperator.identity());
    }

    /**
     * As {@link #end(Duration, Duration)}, and each wait is taken through {@code cap}: a stopping program gives what is left of its deadline here ({@link StopDeadline#limit}), so
     * that the waits do not go past it. Every process that is found is asked to end, whatever time is left.
     *
     * @param grace the time given to the processes to end by themselves; zero to kill without asking
     * @param wait how long each round of the kill waits for the processes it killed
     * @param cap bounds each wait
     * @return the processes that are still running
     * @throws NullPointerException when {@code grace}, {@code wait}, {@code cap} or a value {@code cap} returns is null
     * @throws IllegalArgumentException when {@code grace} or {@code wait} is negative
     */
    public List<ProcessHandle> end(Duration grace, Duration wait, UnaryOperator<Duration> cap) {
        requireNotNegative(grace, "grace");
        requireNotNegative(wait, "wait");
        Objects.requireNonNull(cap, "cap");
        look();
        if (!grace.isZero()) {
            ask();
            awaitAsked(Objects.requireNonNull(cap.apply(grace), "cap returned null"));
            look();
        }
        return kill(wait, cap);
    }

    private static void requireNotNegative(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative()) {
            throw new IllegalArgumentException("The " + name + " is not negative: " + value);
        }
    }

    private void ask() {
        Optional<ProcessHandle> spare = spared.get();
        for (ProcessHandle member : handles()) {
            if (!isSpared(member, spare)) {
                Process process = started.get(member);
                if (process == null) {
                    member.destroy();
                } else {
                    process.destroy();
                }
            }
        }
    }

    /** Waits, at most {@code grace}, until the asked processes have ended; an interrupt ends the wait and stays set. */
    private void awaitAsked(Duration grace) {
        long deadline = System.nanoTime() + TimeUnit.NANOSECONDS.convert(grace);
        Optional<ProcessHandle> spare = spared.get();
        try {
            for (ProcessHandle member : handles()) {
                if (isSpared(member, spare)) {
                    continue;
                }
                Process process = started.get(member);
                if (process != null ? !process.waitFor(left(deadline), TimeUnit.NANOSECONDS) : !awaitEnd(watch(member), member, deadline)) {
                    return;
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Whether the process ended before the deadline; one that became a zombie has ended. */
    private static boolean awaitEnd(CompletableFuture<Instant> end, ProcessHandle member, long deadline) throws InterruptedException {
        while (!end.isDone()) {
            if (ProcStat.isZombieOrDead(member.pid(), false)) {
                return true;
            }
            long left = left(deadline);
            if (left == 0) {
                return false;
            }
            try {
                end.get(Math.min(left, ZOMBIE_LOOK_NANOS), TimeUnit.NANOSECONDS);
            } catch (TimeoutException notYet) {
                log().log(System.Logger.Level.TRACE, "Process {0} has not ended yet ({1})", Long.toString(member.pid()), notYet.getClass().getSimpleName());
            } catch (ExecutionException unwatched) {
                throw new IllegalStateException("the end of a process could not be watched", unwatched);
            }
        }
        return true;
    }

    /**
     * Kills every process of the tree and waits, at most {@code wait} in each round, until each is seen to end; then lists what each ended one had started and kills that too,
     * until a round finds nothing. One that did not end in its round is listed as it runs, and is killed again with what that finds; when a round finds nothing new it is waited
     * for through one more round without being asked again, and given up when that one finds nothing either. The waits are not interrupted: what was killed is waited for, and an interrupt stays set.
     */
    List<ProcessHandle> kill(Duration wait, UnaryOperator<Duration> cap) {
        boolean interrupted = false;
        List<ProcessHandle> alive = new ArrayList<>();
        List<ProcessHandle> found = handles();
        // a round in which the processes of the round before are only waited for, not killed again
        boolean waitOnly = false;
        for (int round = 0; !found.isEmpty(); round++) {
            Optional<ProcessHandle> spare = spared.get();
            List<ProcessHandle> doomed = found.stream().filter(member -> !isSpared(member, spare)).toList();
            if (doomed.isEmpty()) {
                break;
            }
            if (round == ROUNDS) {
                alive.addAll(doomed);
                break;
            }
            List<CompletableFuture<Instant>> exits = doomed.stream().map(this::watch).toList();
            if (!waitOnly) {
                doomed.forEach(this::destroyForcibly);
            }
            long deadline = System.nanoTime() + TimeUnit.NANOSECONDS.convert(Objects.requireNonNull(cap.apply(wait), "cap returned null"));
            List<ProcessHandle> next = new ArrayList<>();
            List<ProcessHandle> stuck = new ArrayList<>();
            for (int index = 0; index < doomed.size(); index++) {
                ProcessHandle member = doomed.get(index);
                CompletableFuture<Instant> exit = exits.get(index);
                Process process = started.get(member);
                boolean gone;
                while (true) {
                    try {
                        // a process this program started is waited for through its own handle, which is signaled when the operating system has finished ending it
                        gone = process != null ? process.waitFor(left(deadline), TimeUnit.NANOSECONDS) : awaitEnd(exit, member, deadline);
                        break;
                    } catch (InterruptedException again) {
                        interrupted = true;
                    }
                }
                // taken off for the rest of the rounds, which read files that an interrupt would break off
                interrupted |= Thread.interrupted();
                if (gone) {
                    next.addAll(adopt(member, exit.isDone() ? exit.join() : clock.get(), spare, new HashSet<>()));
                } else {
                    stuck.add(member);
                    next.addAll(adopt(member, null, spare, new HashSet<>()));
                }
            }
            waitOnly = !waitOnly && next.isEmpty() && !stuck.isEmpty();
            if (waitOnly) {
                found = stuck;
            } else {
                if (next.isEmpty()) {
                    alive.addAll(stuck);
                } else {
                    next.addAll(stuck);
                }
                found = next;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        kept.stream().filter(ProcessHandle::isAlive).forEach(alive::add);
        if (!alive.isEmpty()) {
            log().log(System.Logger.Level.DEBUG, "Processes of a tree are still running: {0}", describe(alive));
        }
        return List.copyOf(alive);
    }

    private void destroyForcibly(ProcessHandle member) {
        Process process = started.get(member);
        if (process == null) {
            member.destroyForcibly();
        } else {
            process.destroyForcibly();
        }
    }

    private static long left(long deadline) {
        return Math.max(0, deadline - System.nanoTime());
    }

    /**
     * Whether {@code handle} is alive and not a zombie or dead process that nobody has collected yet.
     *
     * @param handle the process
     * @return whether it still runs
     */
    public static boolean isLive(ProcessHandle handle) {
        return handle.isAlive() && !ProcStat.isZombieOrDead(handle.pid(), false);
    }

    /**
     * The id and the program of each process, for a message about processes that are still running.
     *
     * @param processes the processes
     * @return the text
     */
    public static String describe(List<ProcessHandle> processes) {
        return processes.stream()
                .map(process -> "pid " + process.pid() + " " + process.info().command().orElse("(unknown program)"))
                .collect(Collectors.joining(", "));
    }

    private static System.Logger log() {
        return System.getLogger(ProcessTree.class.getName());
    }
}
