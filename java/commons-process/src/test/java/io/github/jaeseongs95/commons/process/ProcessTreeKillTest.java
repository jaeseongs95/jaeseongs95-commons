// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The rounds of {@link ProcessTree#end} over processes of the test: what a process lists beneath itself, and when, is the test's, and no process is started.
 *
 * <pre>
 * k2  the deadline a process that does not end when it is killed is waited for no longer than what is left of the deadline of the stop, and it is reported
 * k3  no time      a process that was found alive is asked to end when no time is left to wait for it (a real process): the wait is tied to the time, the request is not
 * k4  its end      a killed process that is still ending (looked at anew by its id it answers as ended, and so does the wait of an onExit that begins only after the kill) is waited
 *                  for until it has ended, the root and one beneath it, through the wait asked for when the tree was first listed
 * k5  asked before the processes a cancel asked to end without waiting are waited for by the kill that follows
 * k6  real one     when the end of a real process this process started answers, the process is gone by its own handle and its working folder can be renamed
 * k7  made only    a tree that was made and not listed has no thread waiting for its root
 * k8  this one     this process is never asked to end nor waited for, which the JDK refuses: neither as the root (an id given again to this server) nor beneath it
 * k9  once         a process that a listing already named is not listed again: a look of a connected tree lists it once
 * </pre>
 */
@VeridgerKind("UNIT")
class ProcessTreeKillTest {
    private static final Duration GRACE = Duration.ofSeconds(10);
    /** A wait that no test gets through: a kill that waits it out where it must not never answers in {@link #HUNG}. */
    private static final Duration NEVER_OVER = Duration.ofHours(1);
    private static final Duration HUNG = Duration.ofMinutes(1);
    /** A start long before any end the tests see. */
    private static final Instant STARTED = Instant.parse("2020-01-01T00:00:00Z");
    /** Ids far above any the system of the test gives. */
    private static final long IDS = 900_000_000;
    /** A process the test controls: it is alive until it is killed, and killing it ends it. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class Fake implements ProcessHandle {
        private final long pid;
        private final CompletableFuture<ProcessHandle> exit = new CompletableFuture<>();
        /** A process that is asked to end and goes on (the kill is a request): it is alive until the test says it is not. */
        private final boolean stubborn;
        private volatile boolean alive = true;
        private Supplier<Stream<ProcessHandle>> below = Stream::empty;

        Fake(long pid) {
            this(pid, false);
        }

        @Override
        public long pid() {
            return pid;
        }

        @Override
        public Optional<ProcessHandle> parent() {
            return Optional.empty();
        }

        @Override
        public Stream<ProcessHandle> children() {
            return below.get();
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            return below.get();
        }

        @Override
        public Info info() {
            return new StartedAt(STARTED);
        }

        @Override
        public CompletableFuture<ProcessHandle> onExit() {
            return exit;
        }

        @Override
        public boolean supportsNormalTermination() {
            return false;
        }

        @Override
        public boolean destroy() {
            return destroyForcibly();
        }

        @Override
        public boolean destroyForcibly() {
            if (alive && !stubborn) {
                alive = false;
                exit.complete(this);
            }
            return true;
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public int compareTo(ProcessHandle other) {
            return Long.compare(pid, other.pid());
        }
    }

    /**
     * A process this test started that ends only after a whole wait for it through its own handle: asked to end, it goes on until a {@link #waitFor(long, TimeUnit)} that was
     * not interrupted. A wait begun on an interrupted thread throws at once and clears the flag, as the JDK's does.
     */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class SlowToEnd extends Process {
        private final ProcessHandle handle;
        private volatile boolean asked;
        private volatile boolean ended;
        int interruptedWaits;

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            if (Thread.interrupted()) {
                interruptedWaits++;
                throw new InterruptedException();
            }
            if (asked) {
                ended = true;
            }
            return ended;
        }

        @Override
        public int waitFor() throws InterruptedException {
            waitFor(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
            return exitValue();
        }

        @Override
        public Process destroyForcibly() {
            asked = true;
            return this;
        }

        @Override
        public void destroy() {
            asked = true;
        }

        @Override
        public boolean isAlive() {
            return !ended;
        }

        @Override
        public int exitValue() {
            if (!ended) {
                throw new IllegalThreadStateException("the process is still running");
            }
            return 1;
        }

        @Override
        public ProcessHandle toHandle() {
            return handle;
        }

        @Override
        public long pid() {
            return handle.pid();
        }

        @Override
        public java.io.OutputStream getOutputStream() {
            return java.io.OutputStream.nullOutputStream();
        }

        @Override
        public java.io.InputStream getInputStream() {
            return java.io.InputStream.nullInputStream();
        }

        @Override
        public java.io.InputStream getErrorStream() {
            return java.io.InputStream.nullInputStream();
        }
    }

    /**
     * What the JDK does with the wait of {@link ProcessHandle#onExit()}: it hands it to a thread of its own, which opens the process later. The test says when that thread gets to the
     * waits that were asked for so far ({@link #run()}); for a process killed before that, it gets to them after the kill (the kill of an {@link Ending} begins its own pending waits).
     */
    private static final class Reaper {
        private final List<Ending> processes = Collections.synchronizedList(new ArrayList<>());

        void add(Ending process) {
            processes.add(process);
        }

        /** The thread gets to every wait asked for so far. */
        void run() {
            List.copyOf(processes).forEach(Ending::beginWaits);
        }
    }

    /**
     * A process as Windows ends it: a kill only begins its end, and the process is there and holds its files until the operating system has finished ending it ({@link #finishEnd()},
     * the test's). Looked at anew by its id after the kill it answers as one that has ended: {@link #isAlive()}, and the wait of an {@link #onExit()} that begins only after the kill
     * (the JDK's begins on its {@link Reaper}, a little after it is asked for). Only a wait that had begun while the process ran completes at the real end.
     */
    private static final class Ending implements ProcessHandle {
        private final long pid;
        private final CompletableFuture<ProcessHandle> end = new CompletableFuture<>();
        private final CountDownLatch asked = new CountDownLatch(1);
        private volatile boolean running = true;
        private Supplier<Stream<ProcessHandle>> below = Stream::empty;

        /** The waits asked for that the reaper has not got to. */
        private final List<Runnable> pending = Collections.synchronizedList(new ArrayList<>());

        Ending(long pid, Reaper reaper) {
            this.pid = pid;
            reaper.add(this);
        }

        void beginWaits() {
            List<Runnable> due;
            synchronized (pending) {
                due = new ArrayList<>(pending);
                pending.clear();
            }
            due.forEach(Runnable::run);
        }

        /** The operating system has finished ending the process. */
        void finishEnd() {
            end.complete(this);
        }

        /** Whether a thread was asked to wait for the end of the process and has not begun to. */
        boolean waitedFor() {
            return !pending.isEmpty();
        }

        boolean gone() {
            return end.isDone();
        }

        @Override
        public long pid() {
            return pid;
        }

        @Override
        public Optional<ProcessHandle> parent() {
            return Optional.empty();
        }

        @Override
        public Stream<ProcessHandle> children() {
            return below.get();
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            return below.get();
        }

        @Override
        public Info info() {
            return new StartedAt(STARTED);
        }

        @Override
        public CompletableFuture<ProcessHandle> onExit() {
            CompletableFuture<ProcessHandle> exit = new CompletableFuture<>();
            // the wait opens the process when the reaper gets to it: running, it waits for the real end; ending, it cannot open it and takes it for ended
            Runnable wait = () -> {
                if (running) {
                    end.thenAccept(exit::complete);
                } else {
                    exit.complete(this);
                }
            };
            if (running) {
                pending.add(wait);
            } else {
                wait.run();
            }
            return exit;
        }

        @Override
        public boolean supportsNormalTermination() {
            return false;
        }

        @Override
        public boolean destroy() {
            return destroyForcibly();
        }

        @Override
        public boolean destroyForcibly() {
            running = false;
            asked.countDown();
            // the waits of this process that were asked for and had not begun start now, after its kill
            beginWaits();
            return true;
        }

        @Override
        public boolean isAlive() {
            return running;
        }

        @Override
        public int compareTo(ProcessHandle other) {
            return Long.compare(pid, other.pid());
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ProcessHandle handle && handle.pid() == pid;
        }

        @Override
        public int hashCode() {
            return Long.hashCode(pid);
        }
    }

    /**
     * Runs {@code kill} on a thread of its own and, once it has asked all the {@code processes} to end and waits, ends them one after another: what the kill answered and whether
     * they had all ended when it did. While one of them has not ended the kill must not answer.
     */
    private static boolean[] answerAndGoneWhenAnswered(List<Ending> processes, Predicate<UnaryOperator<Duration>> kill) throws InterruptedException {
        boolean[] outcome = new boolean[2];
        CountDownLatch waiting = new CountDownLatch(1);
        Thread killer = new Thread(() -> {
            // the kill looks at the time that is left right before it waits
            outcome[0] = kill.test(left -> {
                waiting.countDown();
                return left;
            });
            outcome[1] = processes.stream().allMatch(Ending::gone);
        }, "kill");
        killer.start();
        for (Ending each : processes) {
            assertTrue(each.asked.await(30, TimeUnit.SECONDS), "the kill asked the process " + each.pid() + " to end");
        }
        assertTrue(waiting.await(30, TimeUnit.SECONDS), "the kill waits for the processes it asked to end");
        for (Ending each : processes) {
            // an answer that comes too early comes at once: nothing but the end of this process is left to wait for
            assertFalse(killer.join(Duration.ofMillis(100)), "the kill answered before the process " + each.pid() + " had ended");
            each.finishEnd();
        }
        killer.join(TimeUnit.SECONDS.toMillis(30));
        assertFalse(killer.isAlive(), "the kill answered once the processes had ended");
        return outcome;
    }

    private static ProcessTree empty() {
        return new ProcessTree(Instant::now, Set.of(), _ -> Optional.empty());
    }

    private static ProcessTree tree(ProcessHandle root) {
        ProcessTree tree = empty();
        tree.add(root);
        return tree;
    }

    /** The tree of a process that turns out to be another's is dropped: each one waited for would hold a thread of this server for as long as that process lives. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0864")
    void aTreeThatWasOnlyMadeLeavesNoThreadWaitingForTheEndOfItsRoot() {
        Ending root = new Ending(IDS + 1, new Reaper());

        ProcessTree tree = empty();
        tree.addUnwatched(root);

        assertFalse(root.waitedFor());
        tree.look();
        assertTrue(root.waitedFor(), "a tree that is listed is one to be killed, and its root is waited for from then on");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0865")
    void aTreeWhoseRootIsTheProcessTheTestsRunInIsMadeAndListedWithoutAskingForItsEnd() {
        ProcessTree tree = ProcessTree.aliveWithId(ProcessHandle.current().pid()).orElseThrow();

        // the JDK throws IllegalStateException for the end of the process it runs in; neither the making nor a listing may ask for it
        tree.look();

        assertEquals(ProcessHandle.current().pid(), tree.pid());
        assertEquals(ProcessHandle.current().info().startInstant(), tree.startedAt());
        assertFalse(tree.found(ProcessHandle.current().pid()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0021")
    void killingATreeRootedAtThisProcessReturnsFalseImmediately() {
        ProcessTree tree = tree(ProcessHandle.current());
        List<ProcessHandle> alive = assertTimeoutPreemptively(HUNG, () -> tree.end(Duration.ZERO, NEVER_OVER));
        assertEquals(List.of(ProcessHandle.current()), alive);
    }

    /**
     * A process found beneath the root can be this process (a root a server before this one left running may have started it): the kill goes on with the others and does not
     * ask the JDK to destroy the process it runs in, which it refuses with an exception.
     */
    @Test
    @VeridgerCase("CF-TC-UNIT-0866")
    void aKillThatFindsThisProcessBeneathTheRootEndsTheOthersAndSaysThatOneIsAlive() {
        Fake root = new Fake(IDS + 1);
        Fake other = new Fake(IDS + 2);
        root.below = () -> Stream.of(ProcessHandle.current(), other);
        ProcessTree tree = tree(root);

        List<ProcessHandle> alive = assertTimeoutPreemptively(HUNG, () -> tree.end(Duration.ZERO, NEVER_OVER));

        assertFalse(root.isAlive());
        assertFalse(other.isAlive());
        assertTrue(tree.found(other.pid()));
        assertEquals(List.of(ProcessHandle.current()), alive, "this process is alive, so the end does not say the tree ended");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0881")
    void theProcessesACancelAskedToEndAreWaitedForByTheKillThatFollows() throws Exception {
        Reaper reaper = new Reaper();
        Ending root = new Ending(IDS + 1, reaper);
        ProcessTree tree = tree(root);
        tree.look();
        reaper.run();
        tree.requestKill();

        boolean[] outcome = answerAndGoneWhenAnswered(List.of(root), cap -> tree.end(Duration.ZERO, GRACE, cap).isEmpty());

        assertTrue(outcome[0]);
        assertTrue(outcome[1], "the kill waited for the process the cancel had asked to end");
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0882")
    @ValueSource(booleans = {true, false})
    void aKilledProcessThatIsStillEndingIsWaitedForUntilItHasEndedWhicheverEndsFirst(boolean rootFirst) throws Exception {
        Reaper reaper = new Reaper();
        Ending root = new Ending(IDS + 1, reaper);
        Ending child = new Ending(IDS + 2, reaper);
        root.below = () -> Stream.of(child);
        ProcessTree tree = tree(root);
        tree.look();
        reaper.run(); // the sampling goes on for a while before the kill: the reaper has got to the waits asked for when the processes were found

        boolean[] outcome = answerAndGoneWhenAnswered(rootFirst ? List.of(root, child) : List.of(child, root), cap -> tree.end(Duration.ZERO, GRACE, cap).isEmpty());

        assertTrue(outcome[0]);
        assertTrue(outcome[1], "the kill answered after both had ended: their waits began when they were found, not at the kill");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0883")
    void whenTheKillOfARealProcessAnswersTheProcessIsGoneAndItsWorkingFolderCanBeRenamed(@TempDir Path parent) throws Exception {
        Path work = Files.createDirectories(parent.resolve("work"));
        ChildPrograms.program(work, "Waiter", WAITER);
        Process process = new ProcessBuilder(ChildPrograms.JAVA, ChildPrograms.JAVA_HEAP, "-cp", ".", "Waiter").directory(work.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            ChildPrograms.awaitFile(work.resolve("started.txt"));

            assertEquals(List.of(), ProcessTree.of(process).end(Duration.ZERO, GRACE));

            // the process's own handle, which the JDK opened when it started it, is signaled only when the operating system has finished ending it
            assertFalse(process.isAlive(), "the process is still ending when the kill answers");
            // one attempt: a process that has ended holds no folder
            Path aside = parent.resolve("work-moved");
            Files.move(work, aside);
            Files.move(aside, work);
        } finally {
            process.destroyForcibly();
            process.waitFor();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0884")
    void anInterruptOfTheKillingThreadDoesNotCutTheWaitForTheRootShortAndIsKept() {
        SlowToEnd process = new SlowToEnd(new Fake(IDS + 1));
        ProcessTree tree = empty();
        tree.add(process);

        Thread.currentThread().interrupt(); // the thread that kills was asked to stop before the kill began
        List<ProcessHandle> alive;
        boolean interruptKept;
        try {
            alive = tree.end(Duration.ZERO, GRACE);
        } finally {
            interruptKept = Thread.interrupted(); // read and cleared, so nothing after this test runs with it
        }

        assertEquals(1, process.interruptedWaits, "the first wait for the root's end was interrupted");
        assertEquals(List.of(), alive);
        assertFalse(process.isAlive(), "the kill answered before the root had ended");
        assertTrue(interruptKept, "the interrupt the killing thread had is set again when the kill answers");
    }

    /** As the handles of the JDK, two processes that had one id one after the other are two processes. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0885")
    void aProcessThatGotTheIdOfAnEndedOneIsKilledAsAProcessOfItsOwn() {
        Fake root = new Fake(IDS + 1);
        Fake earlier = new Fake(IDS + 2);
        Fake later = new Fake(IDS + 2);
        AtomicReference<Fake> below = new AtomicReference<>(earlier);
        root.below = () -> Stream.of(below.get());
        ProcessTree tree = tree(root);
        tree.look();
        earlier.destroyForcibly();
        below.set(later);

        tree.end(Duration.ZERO, GRACE);

        assertFalse(later.isAlive(), "the process that runs under the id now is still alive");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0886")
    void aProcessThatDoesNotEndIsWaitedForNoLongerThanWhatIsLeftOfTheDeadlineOfTheStop() {
        Fake root = new Fake(IDS + 1, true);
        StopDeadline stop = new StopDeadline(Duration.ofMillis(100));
        stop.arm();

        // without the deadline the kill waits for its whole wait for a process that stays alive, which this one never gets through: only a kill that keeps the deadline answers
        List<ProcessHandle> alive = assertTimeoutPreemptively(HUNG, () -> tree(root).end(Duration.ZERO, NEVER_OVER, stop::limit));

        assertEquals(List.of(root), alive, "a process of the tree was still alive when the kill gave up");
        assertTrue(root.isAlive());
        assertEquals(Duration.ZERO, stop.remaining(), "it gave up when the deadline had passed, not before");
    }

    /** Writes a file when it is running and does not end by itself. */
    private static final String WAITER = """
            public class Waiter {
                public static void main(String[] args) throws Exception {
                    java.nio.file.Files.writeString(java.nio.file.Path.of("started.txt"), "started");
                    Thread.sleep(600_000);
                }
            }
            """;

    @Test
    @VeridgerCase("CF-TC-UNIT-0887")
    void aProcessFoundAliveIsAskedToEndEvenWhenNoTimeIsLeftToWaitForIt(@TempDir Path work) throws Exception {
        ChildPrograms.program(work, "Waiter", WAITER);
        Process process = new ProcessBuilder(ChildPrograms.JAVA, ChildPrograms.JAVA_HEAP, "-cp", ".", "Waiter").directory(work.toFile()).start();
        try {
            ChildPrograms.awaitFile(work.resolve("started.txt"));

            // the stop of the server has no time left: only the wait is tied to the time, a process that was found is asked to end all the same
            tree(process.toHandle()).end(Duration.ZERO, GRACE, _ -> Duration.ZERO);

            // what is waited for is the end of the real process (the operating system's wait on it), which only the request for it can bring about; the limit ends the test if it never comes
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "the process was asked to end and did");
        } finally {
            process.destroyForcibly();
            process.waitFor();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0888")
    void aSampleListsAConnectedTreeOnce() {
        Fake root = new Fake(IDS + 1);
        Fake child = new Fake(IDS + 2);
        Fake grandchild = new Fake(IDS + 3);
        AtomicInteger listings = new AtomicInteger();
        root.below = () -> {
            listings.incrementAndGet();
            return Stream.of(child, grandchild);
        };
        child.below = grandchild.below = () -> {
            listings.incrementAndGet();
            return Stream.empty();
        };
        ProcessTree tree = tree(root);
        tree.look();
        listings.set(0);

        tree.look();

        assertEquals(1, listings.get(), "the listing of the root holds what is beneath the processes it names");
    }
}
