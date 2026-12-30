// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/**
 * The rounds of {@link ProcessTree#kill(Duration)} with the listing of the processes beneath one process given by the test (the constructor takes it; the product's is
 * {@link ProcessHandle#descendants()}), so what each listing answers and when is the test's and no process is started.
 *
 * <pre>
 * k1  the rounds   a tree that grows at every listing is killed round after round until a listing finds nothing alive, and the kill answers true
 * k2  the deadline a process that does not end when it is killed is waited for no longer than what is left of the deadline of the stop, and the
 *                  kill answers false
 * k3  no time      a process that was found alive is asked to end when no time is left to wait for it (a real process): the wait is tied to the time, the request is not
 * k4  its end      a killed process that is still ending (looked at anew by its id it answers as ended, and so does the wait of an onExit that begins only after the kill) is waited
 *                  for until it has ended, the root and one beneath it, through the wait asked for when the tree was first listed: the kill answers only then
 * k5  asked before the processes a cancel asked to end without waiting are waited for by the kill that follows
 * k6  real one     when the kill of a real process this process started answers, the process is gone by its own handle and its working folder can be renamed
 * k7  made only    a tree that was made and not listed has no thread waiting for its root: the finder of a process a previous server left makes it before it has told that process from
 *                  another that was given its id
 * k8  this one     this process is never asked to end nor waited for, which the JDK refuses: neither as the root (an id given again to this server) nor beneath it
 * k9  once         a process that a listing of the same sample already named is not listed again: a sample of a connected tree lists it once
 * </pre>
 */
@VeridgerKind("UNIT")
class ProcessTreeKillTest {
    private static final Duration GRACE = Duration.ofSeconds(10);
    /** A process the test controls: it is alive until it is killed, and killing it ends it. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class Fake implements ProcessHandle {
        private final long pid;
        private final CompletableFuture<ProcessHandle> exit = new CompletableFuture<>();
        /** A process that is asked to end and goes on (the kill is a request): it is alive until the test says it is not. */
        private final boolean stubborn;
        private volatile boolean alive = true;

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
            return Stream.empty();
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            return Stream.empty();
        }

        @Override
        public Info info() {
            throw new UnsupportedOperationException("the kill does not ask for the information of a process");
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
            return Stream.empty();
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            return Stream.empty();
        }

        @Override
        public Info info() {
            throw new UnsupportedOperationException("the kill does not ask for the information of a process");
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

    /** The tree of a process that turns out to be another's is dropped: each one waited for would hold a thread of this server for as long as that process lives. */
    @Test
    void aTreeThatWasOnlyMadeLeavesNoThreadWaitingForTheEndOfItsRoot() {
        Ending root = new Ending(1, new Reaper());

        ProcessTree tree = new ProcessTree(root, _ -> Stream.empty());

        assertFalse(root.waitedFor());
        tree.sample();
        assertTrue(root.waitedFor(), "a tree that is listed is one to be killed, and its root is waited for from then on");
    }

    @Test
    void aTreeWhoseRootIsTheProcessTheTestsRunInIsMadeAndListedWithoutAskingForItsEnd() {
        ProcessTree tree = ProcessTree.aliveWithId(ProcessHandle.current().pid()).orElseThrow();

        // the JDK throws IllegalStateException for the end of the process it runs in; neither the making nor a listing may ask for it
        tree.sample();

        assertEquals(ProcessHandle.current().pid(), tree.pid());
        assertEquals(ProcessHandle.current().info().startInstant(), tree.startedAt());
        assertFalse(tree.found(ProcessHandle.current().pid()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0021")
    void killingATreeRootedAtThisProcessReturnsFalseImmediately() {
        ProcessTree tree = new ProcessTree(ProcessHandle.current(), _ -> Stream.empty());
        boolean noneAlive = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> tree.kill(GRACE));
        assertFalse(noneAlive);
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    void rejectsNullAndNegativeGraceOrNullCap() {
        ProcessTree tree = new ProcessTree(new Fake(1), _ -> Stream.empty());
        assertThrows(NullPointerException.class, () -> tree.kill(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> tree.kill(Duration.ofMillis(-1)));
        assertThrows(NullPointerException.class, () -> tree.kill(GRACE, nullValue()));
    }

    /**
     * A process found beneath the root can be this process (a root a server before this one left running may have started it): the kill goes on with the others and does not
     * ask the JDK to destroy the process it runs in, which it refuses with an exception.
     */
    @Test
    void aKillThatFindsThisProcessBeneathTheRootEndsTheOthersAndSaysThatOneIsAlive() {
        Fake root = new Fake(1);
        Fake other = new Fake(2);
        ProcessTree tree = new ProcessTree(root, handle -> handle == root ? Stream.of(ProcessHandle.current(), other) : Stream.empty());

        boolean noneAlive = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> tree.kill(GRACE));

        assertFalse(root.isAlive());
        assertFalse(other.isAlive());
        assertTrue(tree.found(other.pid()));
        assertFalse(noneAlive, "this process is alive, so the kill does not say the tree ended");
    }

    @Test
    void theProcessesACancelAskedToEndAreWaitedForByTheKillThatFollows() throws Exception {
        Reaper reaper = new Reaper();
        Ending root = new Ending(1, reaper);
        ProcessTree tree = new ProcessTree(root, _ -> Stream.empty());
        tree.sample();
        reaper.run();
        tree.requestKill();

        boolean[] outcome = answerAndGoneWhenAnswered(List.of(root), cap -> tree.kill(GRACE, cap));

        assertTrue(outcome[0]);
        assertTrue(outcome[1], "the kill waited for the process the cancel had asked to end");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aKilledProcessThatIsStillEndingIsWaitedForUntilItHasEndedWhicheverEndsFirst(boolean rootFirst) throws Exception {
        Reaper reaper = new Reaper();
        Ending root = new Ending(1, reaper);
        Ending child = new Ending(2, reaper);
        ProcessTree tree = new ProcessTree(root, of -> of == root ? Stream.of(child) : Stream.empty());
        tree.sample();
        reaper.run(); // the sampling goes on for a while before the kill: the reaper has got to the waits asked for when the processes were found

        boolean[] outcome = answerAndGoneWhenAnswered(rootFirst ? List.of(root, child) : List.of(child, root), cap -> tree.kill(GRACE, cap));

        assertTrue(outcome[0]);
        assertTrue(outcome[1], "the kill answered after both had ended: their waits began when they were found, not at the kill");
    }

    @Test
    void whenTheKillOfARealProcessAnswersTheProcessIsGoneAndItsWorkingFolderCanBeRenamed(@TempDir Path parent) throws Exception {
        Path work = Files.createDirectories(parent.resolve("work"));
        ChildPrograms.program(work, "Waiter", WAITER);
        Process process = new ProcessBuilder(ChildPrograms.JAVA, ChildPrograms.JAVA_HEAP, "-cp", ".", "Waiter").directory(work.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            ChildPrograms.awaitFile(work.resolve("started.txt"));

            assertTrue(ProcessTree.of(process).kill(GRACE));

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
    void anInterruptOfTheKillingThreadDoesNotCutTheWaitForTheRootShortAndIsKept() {
        SlowToEnd process = new SlowToEnd(new Fake(1));

        Thread.currentThread().interrupt(); // the thread that kills was asked to stop before the kill began
        boolean answered;
        boolean interruptKept;
        try {
            answered = ProcessTree.of(process).kill(GRACE);
        } finally {
            interruptKept = Thread.interrupted(); // read and cleared, so nothing after this test runs with it
        }

        assertEquals(1, process.interruptedWaits, "the first wait for the root's end was interrupted");
        assertTrue(answered);
        assertFalse(process.isAlive(), "the kill answered before the root had ended");
        assertTrue(interruptKept, "the interrupt the killing thread had is set again when the kill answers");
    }

    /** As the handles of the JDK, two processes that had one id one after the other are two processes. */
    @Test
    void aProcessThatGotTheIdOfAnEndedOneIsKilledAsAProcessOfItsOwn() {
        Fake root = new Fake(1);
        Fake earlier = new Fake(2);
        Fake later = new Fake(2);
        AtomicReference<Fake> below = new AtomicReference<>(earlier);
        ProcessTree tree = new ProcessTree(root, of -> of == root ? Stream.of(below.get()) : Stream.empty());
        tree.sample();
        earlier.destroyForcibly();
        below.set(later);

        tree.kill(GRACE);

        assertFalse(later.isAlive(), "the process that runs under the id now is still alive");
    }

    @Test
    void aTreeThatGrowsAtEveryListingIsKilledRoundAfterRoundUntilNothingIsAliveAndThenTheKillEnds() {
        Fake root = new Fake(1);
        List<Fake> made = List.of(new Fake(2), new Fake(3), new Fake(4));
        AtomicInteger listings = new AtomicInteger();
        // the k-th listing of the root finds the first k processes that have been started (three in all), alive or not
        Function<ProcessHandle, Stream<ProcessHandle>> listing = of -> of != root ? Stream.empty()
                : made.stream().limit(listings.incrementAndGet()).map(ProcessHandle.class::cast);

        boolean noneAlive = new ProcessTree(root, listing).kill(GRACE);

        assertTrue(noneAlive);
        assertFalse(root.isAlive());
        made.forEach(each -> assertFalse(each.isAlive(), "the process " + each.pid() + " is still alive"));
    }

    @Test
    void aProcessThatDoesNotEndIsWaitedForNoLongerThanWhatIsLeftOfTheDeadlineOfTheStop() {
        Fake root = new Fake(1, true);
        StopDeadline stop = new StopDeadline(Duration.ofMillis(100));
        stop.arm();

        // without the deadline the kill waits for its whole grace for a process that stays alive: a kill that keeps the deadline has ended before that grace is over
        boolean noneAlive = assertTimeoutPreemptively(GRACE, () -> new ProcessTree(root, _ -> Stream.empty()).kill(GRACE, stop::limit));

        assertFalse(noneAlive, "a process of the tree was still alive when the kill gave up");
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
    void aProcessFoundAliveIsAskedToEndEvenWhenNoTimeIsLeftToWaitForIt(@TempDir Path work) throws Exception {
        ChildPrograms.program(work, "Waiter", WAITER);
        Process process = new ProcessBuilder(ChildPrograms.JAVA, ChildPrograms.JAVA_HEAP, "-cp", ".", "Waiter").directory(work.toFile()).start();
        try {
            ChildPrograms.awaitFile(work.resolve("started.txt"));

            // the stop of the server has no time left: only the wait is tied to the time, a process that was found is asked to end all the same
            boolean noneAlive = new ProcessTree(process.toHandle(), ProcessHandle::descendants).kill(GRACE, _ -> Duration.ZERO);

            assertFalse(noneAlive, "no time was left to see that it ended: the kill does not claim it");
            // what is waited for is the end of the real process (the operating system's wait on it), which only the request for it can bring about; the limit ends the test if it never comes
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "the process was asked to end and did");
        } finally {
            process.destroyForcibly();
            process.waitFor();
        }
    }

    @Test
    void aSampleListsAConnectedTreeOnce() {
        Fake root = new Fake(1);
        Fake child = new Fake(2);
        Fake grandchild = new Fake(3);
        AtomicInteger listings = new AtomicInteger();
        ProcessTree tree = new ProcessTree(root, each -> {
            listings.incrementAndGet();
            return each.pid() == 1 ? Stream.of(child, grandchild) : Stream.empty();
        });
        tree.sample();
        listings.set(0);

        tree.sample();

        assertEquals(1, listings.get(), "the listing of the root holds what is beneath the processes it names");
    }
}
