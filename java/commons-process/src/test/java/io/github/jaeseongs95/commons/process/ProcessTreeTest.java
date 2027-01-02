// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * {@link ProcessTree#end} over processes of this test (ids, parents and start times it chooses, and what a process does in the instant it is ended), so that the order of what
 * happens is exact. A world behaves as one of the two families of systems do: as Windows' ({@code World#World()}): a process whose parent ended still names the parent's id; or as
 * Linux's and macOS's ({@link World#posix()}): a process whose parent ended is given another parent (init) at once and is named by no look of its old parent. In both an id is given
 * again to a later process. The system lists only processes that are alive, so a process lists only what it reaches through living ones.
 */
@VeridgerKind("UNIT")
class ProcessTreeTest {
    private static final long IDS = 900_000_000;
    private static final Instant T0 = Instant.parse("2026-12-06T00:00:00Z");

    /** The processes of one case, with the lookups {@link ProcessTree} makes of them (as the JDK makes them of the operating system's). */
    @NullMarked
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private static final class World {
        private final List<Fake> processes = new ArrayList<>();
        /** Whether a process whose parent ended is given another parent (id 1) at once, as Linux and macOS do; Windows leaves the parent's id on it. */
        private final boolean reparentsOrphans;
        /** The world's time, which the start times are on; a process that ends is seen to end at what it says then. */
        private Supplier<Instant> clock = () -> T0.plusSeconds(100);

        World() {
            this(false);
        }

        /** A world that behaves as Linux and macOS do: the children of an ended process are given to init. */
        static World posix() {
            return new World(true);
        }

        /** The ids a case gives are shifted by {@link #IDS}, so none is the id of the process the tests run in or of one above it. */
        Fake start(long pid, long parent, int second) {
            return start(pid, parent, Duration.ofSeconds(second));
        }

        Fake start(long pid, long parent, Duration afterT0) {
            return add(pid, parent, T0.plus(afterT0));
        }

        /** A process whose start the system does not tell. */
        Fake startUntimed(long pid, long parent) {
            return add(pid, parent, null);
        }

        private Fake add(long pid, long parent, @Nullable Instant start) {
            Fake process = new Fake(this, IDS + pid, IDS + parent, start);
            processes.add(process);
            return process;
        }

        Optional<ProcessHandle> of(long pid) {
            return processes.stream().filter(process -> process.pid == pid && process.alive).map(ProcessHandle.class::cast).findFirst();
        }

        /** As the JDK: the living processes naming the parent's id that started at or after it, and what those reach. */
        private void collect(long parent, Instant parentStart, List<ProcessHandle> all) {
            for (Fake process : List.copyOf(processes)) {
                if (process.alive && process.parent == parent && (process.start == null || !process.start.isBefore(parentStart)) && !all.contains(process)) {
                    all.add(process);
                    collect(process.pid, process.start == null ? parentStart : process.start, all);
                }
            }
        }

        /** The time moves on by one second each time a process is seen to end: the first ends at second 1, the next at second 2, and so on. */
        void tickAtEachEnd() {
            AtomicInteger seconds = new AtomicInteger();
            clock = () -> T0.plusSeconds(seconds.incrementAndGet());
        }

        ProcessTree tree() {
            return new ProcessTree(() -> clock.get(), Set.of(), this::of);
        }
    }

    /** A process of a {@link World}; {@code onEnd} runs in the instant it is ended, before it is gone. */
    private static final class Fake implements ProcessHandle {
        private final World world;
        private final long pid;
        private long parent;
        private final @Nullable Instant start;
        /** Runs while what is beneath the process is listed, before it is collected. */
        private Runnable whileListed = () -> { };
        private boolean alive = true;
        private final CompletableFuture<ProcessHandle> exit = new CompletableFuture<>();
        /** How many times it must be asked to end before it is gone (more than one: a process that keeps running through the first request). */
        private int requestsToEnd = 1;
        private int requests;
        /** How many times what is beneath it was listed. */
        private int listings;
        private Runnable onEnd = () -> { };
        private Runnable afterEnd = () -> { };

        Fake(World world, long pid, long parent, @Nullable Instant start) {
            this.world = world;
            this.pid = pid;
            this.parent = parent;
            this.start = start;
        }

        @Override
        public long pid() {
            return pid;
        }

        @Override
        public Optional<ProcessHandle> parent() {
            return world.of(parent);
        }

        @Override
        public Stream<ProcessHandle> children() {
            return descendants().filter(process -> ((Fake) process).parent == pid);
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            listings++;
            whileListed.run();
            List<ProcessHandle> all = new ArrayList<>();
            world.collect(pid, start == null ? Instant.MIN : start, all);
            return all.stream();
        }

        @Override
        public Info info() {
            return new StartedAt(start);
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

        /** The process ends, as when it is done by itself. */
        void finish() {
            alive = false;
            exit.complete(this);
        }

        @Override
        public boolean destroyForcibly() {
            if (!alive) {
                return false;
            }
            requests++;
            if (requests == 1) {
                onEnd.run();
            }
            if (requests < requestsToEnd) {
                return true;
            }
            alive = false;
            exit.complete(this);
            if (world.reparentsOrphans) {
                world.processes.stream().filter(process -> process.parent == pid).forEach(process -> process.parent = 1);
            }
            afterEnd.run();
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

    private static List<ProcessHandle> end(Fake command, World world) {
        return end(command, world, Optional::empty);
    }

    private static List<ProcessHandle> end(Fake command, World world, Supplier<Optional<ProcessHandle>> spared) {
        ProcessTree tree = world.tree().spare(spared);
        tree.add(command);
        return tree.end(Duration.ZERO, Duration.ofMillis(10));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0889")
    void aProcessStartedInTheInstantItsParentIsEndedIsEndedByALaterLook() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake[] late = new Fake[1];
        helper.onEnd = () -> late[0] = world.start(300, 200, 2);

        assertEquals(List.of(), end(command, world));

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended");
        assertFalse(late[0].isAlive(), "the process the helper started in its last instant is ended by a later look");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0890")
    void anUnrelatedProcessThatGotTheIdOfAnEndedOneIsNotTakenForItAndNeitherIsItsChild() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake[] late = new Fake[1];
        Fake[] unrelated = new Fake[2];
        helper.onEnd = () -> {
            late[0] = world.start(300, 200, 2);
            // Once the helper is gone its id is free: an unrelated process gets it and starts a child of its own, which names the same id and started after the helper.
            helper.alive = false;
            unrelated[0] = world.start(200, 7, 5);
            unrelated[1] = world.start(400, 200, 6);
        };

        assertEquals(List.of(), end(command, world));

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(late[0].isAlive(), "the helper's late process is ended: it started before the id was given again");
        assertTrue(unrelated[0].isAlive(), "the process that got the helper's id is not ended");
        assertTrue(unrelated[1].isAlive(), "its child is not ended");
    }

    @ParameterizedTest(name = "orphans are given another parent: {0}")
    @VeridgerCase("CF-TC-UNIT-0891")
    @ValueSource(booleans = {false, true})
    void theServerTheCommandLaunchedAndItsChildKeepRunning(boolean reparentsOrphans) {
        World world = new World(reparentsOrphans);
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake server = world.start(300, 100, 2);
        Fake serverChild = world.start(400, 300, 3);

        assertEquals(List.of(), end(command, world, () -> Optional.of(server)));

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended");
        assertTrue(server.isAlive(), "the server is not ended, also when the command's end gave it another parent");
        assertTrue(serverChild.isAlive(), "nor is its child");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0892")
    void aChildOfAnUnrelatedProcessThatHadTheIdOfAnEndedOneAndEndedIsNotTakenForItsChild() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake[] unrelated = new Fake[2];
        // The helper ends and is seen to end at its world's time (100 s); then its id is given to an unrelated process (a launcher), which starts a child and ends before the
        // next look: no process runs under the id any more, and the child names it.
        helper.afterEnd = () -> {
            unrelated[0] = world.start(200, 7, 105);
            unrelated[1] = world.start(400, 200, 106);
            unrelated[0].alive = false;
        };

        assertEquals(List.of(), end(command, world));

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended");
        assertTrue(unrelated[1].isAlive(), "the child of the process that had the helper's id is not ended: it started after the helper was seen to end");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0893")
    void whereOrphansAreReparentedAProcessBelowARunningHelperIsEndedWithIt() {
        World world = World.posix();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake below = world.start(300, 200, 2);

        assertEquals(List.of(), end(command, world));

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended");
        assertFalse(below.isAlive(), "the process below the helper is found through its parent, which ran at the look");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0894")
    void whereOrphansAreReparentedAHelperThatKeepsRunningThroughARoundHasWhatItStartedEndedByTheNext() {
        World world = World.posix();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake[] late = new Fake[1];
        helper.requestsToEnd = 2;
        helper.onEnd = () -> late[0] = world.start(300, 200, 2);

        assertEquals(List.of(), end(command, world));

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended by the second round");
        assertFalse(late[0].isAlive(), "what the helper started while it still ran is found below it by the second round");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0895")
    void sparingRootSparesRootAndAllDescendants() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake child = world.start(200, 100, 1);
        Fake grandchild = world.start(300, 200, 2);

        assertEquals(List.of(), end(command, world, () -> Optional.of(command)));

        assertTrue(command.isAlive(), "spared root remains alive");
        assertTrue(child.isAlive(), "child of spared root remains alive");
        assertTrue(grandchild.isAlive(), "grandchild of spared root remains alive");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0360")
    void aChildStartedAfterItsParentEndedInAnEarlierRoundIsLeftAlone() {
        World world = new World();
        world.tickAtEachEnd();
        Fake parent = world.start(100, 1, 0);
        Fake[] made = new Fake[3];
        // The parent starts a child (with a child of its own) as it is stopped; it ends at second 1. While the child is stopped (it ends at second 2) another process that was
        // given the id of the parent starts a process at 1.5.
        parent.onEnd = () -> {
            made[0] = world.start(200, 100, 0);
            made[1] = world.start(300, 200, 0);
            made[0].onEnd = () -> made[2] = world.start(400, 100, Duration.ofMillis(1500));
        };
        ProcessTree tree = world.tree();
        tree.add(parent);

        assertEquals(List.of(), tree.kill(Duration.ofMillis(10), UnaryOperator.identity()));

        Fake child = made[0];
        Fake grandchild = made[1];
        Fake reused = made[2];
        assertEquals(1, parent.requests);
        assertEquals(1, child.requests);
        assertEquals(1, grandchild.requests, "the child of the child");
        assertEquals(0, reused.requests, "started after its parent was seen to end at second 1");
        assertTrue(reused.isAlive());
        assertEquals(List.of(1, 1, 1), List.of(parent.listings, child.listings, grandchild.listings), "what is beneath each ended process is listed once");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0361")
    void eachProcessOfARoundHasItsOwnEnd() {
        World world = new World();
        world.tickAtEachEnd();
        Fake first = world.start(100, 1, 0);
        Fake second = world.start(200, 1, 0);
        Fake older = world.start(300, 100, 0);
        Fake[] reused = new Fake[1];
        // The first ends at second 1, the second at second 2; as the second is stopped, a process that was given the id of the first starts a process at 1.5.
        second.onEnd = () -> reused[0] = world.start(400, 100, Duration.ofMillis(1500));
        ProcessTree tree = world.tree();
        tree.add(first);
        tree.add(second);

        assertEquals(List.of(), tree.kill(Duration.ofMillis(10), UnaryOperator.identity()));

        assertEquals(1, older.requests, "started before its parent ended");
        assertEquals(0, reused[0].requests, "started after its parent was seen to end at second 1");
        assertEquals(List.of(1, 1, 1), List.of(first.listings, second.listings, older.listings));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0362")
    void aTreeThatGrowsAsItIsKilledIsKilledRoundAfterRoundUntilNothingIsFound() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake second = world.start(200, 100, 1);
        Fake[] grown = new Fake[2];
        second.onEnd = () -> {
            grown[0] = world.start(300, 200, 2);
            grown[0].onEnd = () -> grown[1] = world.start(400, 300, 3);
        };
        ProcessTree tree = world.tree();
        tree.add(command);

        assertEquals(List.of(), tree.end(Duration.ZERO, Duration.ofMillis(10)));

        assertFalse(grown[0].isAlive());
        assertFalse(grown[1].isAlive());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0363")
    void aProcessThatOutlivesTheWaitIsNamedAndTheOthersAreEnded() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake stubborn = world.start(200, 100, 1);
        Fake other = world.start(300, 100, 2);
        stubborn.requestsToEnd = Integer.MAX_VALUE;
        ProcessTree tree = world.tree();
        tree.add(command);

        assertEquals(List.of(stubborn), tree.end(Duration.ZERO, Duration.ofMillis(10)));

        assertFalse(command.isAlive());
        assertFalse(other.isAlive());
        assertEquals(1, stubborn.requests, "nothing new was found, so it was not killed again");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0364")
    void aTreeThatNeverStopsStartingIsGivenUp() {
        World world = new World();
        Fake command = world.start(1_000, 1, 0);
        spawning(world, command, new AtomicInteger(1_000));
        ProcessTree tree = world.tree();
        tree.add(command);

        List<ProcessHandle> running = tree.end(Duration.ZERO, Duration.ofMillis(10));

        assertEquals(1, running.size());
        assertEquals(101, tree.handles().size());
        assertEquals(0, ((Fake) running.getFirst()).requests, "found in the last round and not killed any more");
        assertEquals(1, command.requests, "the first process is killed once");
    }

    /** The process starts a child as it is ended, which does the same. */
    private static void spawning(World world, Fake parent, AtomicInteger ids) {
        parent.onEnd = () -> spawning(world, world.start(ids.incrementAndGet(), parent.pid - IDS, 1), ids);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0365")
    void aProcessIsAddedOnce() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        AtomicInteger seen = new AtomicInteger();
        world.clock = () -> T0.plusSeconds(seen.incrementAndGet());
        ProcessTree tree = world.tree();

        tree.add(command);
        tree.add(command);

        assertEquals(List.of(command), tree.handles());
        command.destroyForcibly();
        assertEquals(1, seen.get(), "its end is seen once");
        assertEquals(List.of(command), tree.handles());
    }

    // TODO-CASE A child whose start the system does not tell is left alone.
    @Test
    void aChildWithoutAStartIsLeftAlone() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake unknown = world.startUntimed(200, 100);

        assertEquals(List.of(), end(command, world));

        assertEquals(1, command.requests);
        assertEquals(0, unknown.requests);
    }

    // TODO-CASE A running process that this program started and that has no start time has its descendants ended.
    @Test
    void theDescendantsOfAStartedProcessWithoutAStartTimeAreEnded() {
        World world = new World();
        Fake command = world.startUntimed(100, 1);
        Fake helper = world.start(200, 100, 1);
        Fake below = world.start(300, 200, 2);
        Fake unknown = world.startUntimed(400, 100);
        ProcessTree tree = world.tree();
        tree.add(started(command));

        assertEquals(List.of(), tree.end(Duration.ZERO, Duration.ofMillis(10)));
        assertFalse(helper.isAlive());
        assertFalse(below.isAlive());
        assertEquals(0, unknown.requests);
    }

    // TODO-CASE The descendants of another's process that has no start time are left alone.
    @Test
    void theDescendantsOfAStrangersProcessWithoutAStartTimeAreLeftAlone() {
        World world = new World();
        Fake command = world.startUntimed(100, 1);
        Fake helper = world.start(200, 100, 1);

        assertEquals(List.of(), end(command, world));

        assertFalse(command.isAlive());
        assertEquals(0, helper.requests);
    }

    /** A process this program started, over a handle of the world. */
    private static Process started(Fake handle) {
        return new Process() {
            @Override
            public ProcessHandle toHandle() {
                return handle;
            }

            @Override
            public boolean isAlive() {
                return handle.isAlive();
            }

            @Override
            public boolean waitFor(long timeout, TimeUnit unit) {
                return !handle.isAlive();
            }

            @Override
            public int waitFor() {
                return exitValue();
            }

            @Override
            public int exitValue() {
                return 0;
            }

            @Override
            public void destroy() {
                handle.destroy();
            }

            @Override
            public Process destroyForcibly() {
                handle.destroyForcibly();
                return this;
            }

            @Override
            public OutputStream getOutputStream() {
                return OutputStream.nullOutputStream();
            }

            @Override
            public InputStream getInputStream() {
                return InputStream.nullInputStream();
            }

            @Override
            public InputStream getErrorStream() {
                return InputStream.nullInputStream();
            }
        };
    }

    // TODO-CASE A child of a process that got the id of the owner while the descendants were listed is left alone.
    @Test
    void anIdGivenAgainWhileTheDescendantsAreListedTakesNoStrangerIn() {
        World world = new World();
        Fake helper = world.start(200, 100, 1);
        Fake[] unrelated = new Fake[2];
        // The helper runs when its turn to be listed comes, ends, and its id goes to a stranger that starts a child, all before the listing collects.
        helper.whileListed = () -> {
            if (unrelated[0] == null) {
                helper.finish();
                unrelated[0] = world.start(200, 7, 5);
                unrelated[1] = world.start(400, 200, 6);
            }
        };
        ProcessTree tree = world.tree();
        tree.add(helper);

        assertEquals(List.of(), tree.end(Duration.ZERO, Duration.ofMillis(10)));

        assertEquals(0, unrelated[1].requests, "it is the child of the process that has the id now");
    }

    // TODO-CASE A process that ends later than the wait of its round is waited for once more, and what it started by then is ended.
    @Test
    void aProcessThatEndsAfterItsRoundIsWaitedForOnceMore() {
        World world = World.posix();
        Fake command = world.start(100, 1, 0);
        Fake slow = world.start(200, 100, 1);
        slow.requestsToEnd = Integer.MAX_VALUE;
        Fake[] late = new Fake[1];
        AtomicInteger waits = new AtomicInteger();
        ProcessTree tree = world.tree();
        tree.add(command);

        List<ProcessHandle> running = tree.end(Duration.ZERO, Duration.ofMillis(10), wait -> {
            // the second round only waits: the process starts another one and ends in it
            if (waits.incrementAndGet() == 2) {
                late[0] = world.start(300, 200, 2);
                slow.finish();
            }
            return wait;
        });

        assertEquals(List.of(), running);
        assertEquals(1, slow.requests, "it was not asked again");
        assertFalse(late[0].isAlive(), "what it had started by its end is ended");
        assertEquals(3, waits.get(), "the first round, the round that only waits and the round that kills what was found");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0366")
    void aProcessThatStartedBeforeItsParentAndItsChildrenAreLeftAlone() {
        World world = new World();
        Fake command = world.start(100, 1, 10);
        Fake real = world.start(200, 100, 11);
        Fake older = world.start(300, 100, 1);
        Fake belowOlder = world.start(400, 300, 12);

        assertEquals(List.of(), end(command, world));

        assertFalse(real.isAlive(), "a child started after its parent is ended");
        assertTrue(older.isAlive(), "a process that only has the id of the parent on it is left alone");
        assertTrue(belowOlder.isAlive());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0367")
    void aProtectedProcessAndWhatIsBehindItAreNeverEnded() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake real = world.start(200, 100, 1);
        Fake protectedOne = world.start(300, 100, 2);
        Fake behind = world.start(400, 300, 3);
        ProcessTree tree = new ProcessTree(() -> world.clock.get(), Set.of(protectedOne.pid()), world::of);
        tree.add(command);

        assertEquals(List.of(), tree.end(Duration.ZERO, Duration.ofMillis(10)));

        assertFalse(real.isAlive());
        assertEquals(0, protectedOne.requests);
        assertEquals(0, behind.requests);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0368")
    void theCurrentProcessAndItsAncestorsAreProtected() {
        ProcessHandle current = ProcessHandle.current();

        assertTrue(ProcessTree.currentAndAncestors().contains(current.pid()));
        current.parent().ifPresent(parent -> assertTrue(ProcessTree.currentAndAncestors().contains(parent.pid())));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0369")
    void theProcessesAreAskedToEndBeforeTheyAreKilled() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        command.requestsToEnd = 2;
        ProcessTree tree = world.tree();
        tree.add(command);

        assertEquals(List.of(), tree.end(Duration.ofMillis(10), Duration.ofMillis(10)));

        assertEquals(1, helper.requests, "it ended when it was asked");
        assertEquals(2, command.requests, "it was asked, and killed after the grace");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0370")
    void anInterruptEndsTheGraceAndIsKept() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        command.requestsToEnd = 2;
        ProcessTree tree = world.tree();
        tree.add(command);

        AtomicBoolean interruptKept = new AtomicBoolean();
        // The timeout runs its body on a thread of its own, so the interrupt, the end and the reading of the flag are all in the body. The grace is one that only the interrupt
        // ends in the time of the test.
        List<ProcessHandle> running = assertTimeoutPreemptively(Duration.ofMinutes(1), () -> {
            Thread.currentThread().interrupt();
            try {
                return tree.end(Duration.ofHours(1), Duration.ofMillis(10));
            } finally {
                interruptKept.set(Thread.interrupted());
            }
        });

        assertEquals(List.of(), running);
        assertTrue(interruptKept.get());
        assertFalse(command.isAlive());
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0896")
    void endRejectsInvalidArguments() {
        ProcessTree tree = new World().tree();
        assertThrows(NullPointerException.class, () -> tree.end(nullValue(), Duration.ZERO));
        assertThrows(NullPointerException.class, () -> tree.end(Duration.ZERO, nullValue()));
        assertThrows(NullPointerException.class, () -> tree.end(Duration.ZERO, Duration.ZERO, nullValue()));
        assertThrows(NullPointerException.class, () -> tree.spare(nullValue()));
        assertThrows(NullPointerException.class, () -> tree.add((ProcessHandle) nullValue()));
        assertThrows(IllegalArgumentException.class, () -> tree.end(Duration.ofMillis(-1), Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> tree.end(Duration.ZERO, Duration.ofMillis(-1)));
    }
}
