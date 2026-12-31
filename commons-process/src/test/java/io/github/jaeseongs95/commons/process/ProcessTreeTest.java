// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link ProcessTree#end} over processes of this test (ids, parents and start times it chooses, and what a process does in the instant it is ended), so that the order of what
 * happens is exact. A world behaves as one of the two families of systems do: as Windows' ({@code World#World()}): a process whose parent ended still names the parent's id; or as
 * Linux's and macOS's ({@link World#posix()}): a process whose parent ended is given another parent (init) at once and is named by no look of its old parent. In both an id is given
 * again to a later process. What the second family puts out of every look's reach, a process started in the instant its parent is ended, is told by {@link ProcessTree}.
 */
class ProcessTreeTest {
    private static final Instant T0 = Instant.parse("2026-12-06T00:00:00Z");

    /** The processes of one case, with the lookups {@link ProcessTree} makes of them (as the JDK makes them of the operating system's). */
    @NullMarked
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private static final class World implements ProcessTree.Processes {
        private final List<Fake> processes = new ArrayList<>();
        /** Whether a process whose parent ended is given another parent (id 1) at once, as Linux and macOS do; Windows leaves the parent's id on it. */
        private final boolean reparentsOrphans;
        /** The world's time, which the start times are on; a process that ends is seen to end at it. */
        private final Instant now = T0.plusSeconds(100);
        private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);

        World() {
            this(false);
        }

        /** A world that behaves as Linux and macOS do: the children of an ended process are given to init. */
        static World posix() {
            return new World(true);
        }

        Fake start(long pid, long parent, int second) {
            Fake process = new Fake(this, pid, parent, T0.plusSeconds(second));
            processes.add(process);
            return process;
        }

        @Override
        public Stream<ProcessHandle> children(ProcessHandle parent) {
            // As ProcessHandle#children: the processes naming the parent's id, kept when they started at or after the parent.
            Instant parentStart = parent.info().startInstant().orElseThrow();
            return List.copyOf(processes).stream().filter(process -> process.parent == parent.pid() && !process.start.isBefore(parentStart)).map(ProcessHandle.class::cast);
        }

        @Override
        public Optional<ProcessHandle> of(long pid) {
            return processes.stream().filter(process -> process.pid == pid && process.alive).map(ProcessHandle.class::cast).findFirst();
        }
    }

    /** A process of a {@link World}; {@code onEnd} runs in the instant it is ended, before it is gone. */
    private static final class Fake implements ProcessHandle {
        private final World world;
        private final long pid;
        private long parent;
        private final Instant start;
        private boolean alive = true;
        private final CompletableFuture<ProcessHandle> exit = new CompletableFuture<>();
        /** How many times it must be asked to end before it is gone (more than one: a process that keeps running through the first request). */
        private int requestsToEnd = 1;
        private int requests;
        private Runnable onEnd = () -> { };
        private Runnable afterEnd = () -> { };
        /**
         * When set, a process that is ended (its exit code is set: {@link #isAlive()} is false at once) is not gone until the test completes its {@link #exit}: Windows ends a
         * process in two steps, and the process holds its files (its jar) until the second, which is when {@link #onExit()} completes.
         */
        private boolean lingers;

        Fake(World world, long pid, long parent, Instant start) {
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
            return world.children(this);
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            throw new UnsupportedOperationException("not used by the tree");
        }

        @Override
        public Info info() {
            return new Info() {
                @Override
                public Optional<String> command() {
                    return Optional.empty();
                }

                @Override
                public Optional<String> commandLine() {
                    return Optional.empty();
                }

                @Override
                public Optional<String[]> arguments() {
                    return Optional.empty();
                }

                @Override
                public Optional<Instant> startInstant() {
                    return Optional.of(start);
                }

                @Override
                public Optional<Duration> totalCpuDuration() {
                    return Optional.empty();
                }

                @Override
                public Optional<String> user() {
                    return Optional.empty();
                }
            };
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
            if (!lingers) {
                exit.complete(this);
            }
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

    private static void end(Fake command, World world) {
        end(command, world, Optional::empty);
    }

    private static void end(Fake command, World world, Supplier<Optional<ProcessHandle>> spared) {
        ProcessTree.end(command, spared, world, world.clock, Duration.ofMillis(10), 5);
    }

    /**
     * A process that is ended but takes longer than a round's wait to be gone (its exit code is set at once, its files are let go of later, as a JVM that is ended on a busy
     * Windows machine does): the end does not return while it is not gone, within its rounds, so that what it held (the jar) is free when the end returns. Here it is gone as the
     * third round begins, which the end reaches only by still waiting for it in the second.
     */
    @Test
    void aProcessWhoseExitCodeIsSetButThatIsNotGoneYetIsWaitedForByTheNextRound() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        helper.lingers = true;
        AtomicInteger rounds = new AtomicInteger();

        end(command, world, () -> {
            if (rounds.incrementAndGet() == 3) {
                helper.exit.complete(helper);
            }
            return Optional.empty();
        });

        assertFalse(helper.isAlive(), "the helper is ended");
        assertTrue(helper.exit.isDone(), "the end returns once the helper is gone, not when its exit code is set");
    }

    @Test
    void aProcessStartedInTheInstantItsParentIsEndedIsEndedByALaterLook() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake[] late = new Fake[1];
        helper.onEnd = () -> late[0] = world.start(300, 200, 2);

        end(command, world);

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended");
        assertFalse(late[0].isAlive(), "the process the helper started in its last instant is ended by a later look");
    }

    @Test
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

        end(command, world);

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(late[0].isAlive(), "the helper's late process is ended: it started before the id was given again");
        assertTrue(unrelated[0].isAlive(), "the process that got the helper's id is not ended");
        assertTrue(unrelated[1].isAlive(), "its child is not ended");
    }

    @ParameterizedTest(name = "orphans are given another parent: {0}")
    @ValueSource(booleans = {false, true})
    void theServerTheCommandLaunchedAndItsChildKeepRunning(boolean reparentsOrphans) {
        World world = new World(reparentsOrphans);
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake server = world.start(300, 100, 2);
        Fake serverChild = world.start(400, 300, 3);

        end(command, world, () -> Optional.of(server));

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended");
        assertTrue(server.isAlive(), "the server is not ended, also when the command's end gave it another parent");
        assertTrue(serverChild.isAlive(), "nor is its child");
    }

    @Test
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

        end(command, world);

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended");
        assertTrue(unrelated[1].isAlive(), "the child of the process that had the helper's id is not ended: it started after the helper was seen to end");
    }

    @Test
    void whereOrphansAreReparentedAProcessBelowARunningHelperIsEndedWithIt() {
        World world = World.posix();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake below = world.start(300, 200, 2);

        end(command, world);

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended");
        assertFalse(below.isAlive(), "the process below the helper is found through its parent, which ran at the look");
    }

    @Test
    void whereOrphansAreReparentedAHelperThatKeepsRunningThroughARoundHasWhatItStartedEndedByTheNext() {
        World world = World.posix();
        Fake command = world.start(100, 1, 0);
        Fake helper = world.start(200, 100, 1);
        Fake[] late = new Fake[1];
        helper.requestsToEnd = 2;
        helper.onEnd = () -> late[0] = world.start(300, 200, 2);

        end(command, world);

        assertFalse(command.isAlive(), "the command is ended");
        assertFalse(helper.isAlive(), "the helper is ended by the second round");
        assertFalse(late[0].isAlive(), "what the helper started while it still ran is found below it by the second round");
    }

    @Test
    void sparingRootSparesRootAndAllDescendants() {
        World world = new World();
        Fake command = world.start(100, 1, 0);
        Fake child = world.start(200, 100, 1);
        Fake grandchild = world.start(300, 200, 2);

        end(command, world, () -> Optional.of(command));

        assertTrue(command.isAlive(), "spared root remains alive");
        assertTrue(child.isAlive(), "child of spared root remains alive");
        assertTrue(grandchild.isAlive(), "grandchild of spared root remains alive");
    }

    @Test
    void systemProcessesDelegatesToProcessHandle() {
        ProcessHandle current = ProcessHandle.current();
        assertEquals(Optional.of(current), ProcessTree.Processes.SYSTEM.of(current.pid()));
        assertNotNull(ProcessTree.Processes.SYSTEM.children(current).toList());
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    void endRejectsInvalidArguments() {
        World world = new World();
        Fake root = world.start(100, 1, 0);
        assertThrows(NullPointerException.class, () -> ProcessTree.end(nullValue(), Optional::empty, world, world.clock, Duration.ZERO, 1));
        assertThrows(NullPointerException.class, () -> ProcessTree.end(root, nullValue(), world, world.clock, Duration.ZERO, 1));
        assertThrows(NullPointerException.class, () -> ProcessTree.end(root, Optional::empty, nullValue(), world.clock, Duration.ZERO, 1));
        assertThrows(NullPointerException.class, () -> ProcessTree.end(root, Optional::empty, world, nullValue(), Duration.ZERO, 1));
        assertThrows(NullPointerException.class, () -> ProcessTree.end(root, Optional::empty, world, world.clock, nullValue(), 1));
        assertThrows(IllegalArgumentException.class, () -> ProcessTree.end(root, Optional::empty, world, world.clock, Duration.ofMillis(-1), 1));
        assertThrows(IllegalArgumentException.class, () -> ProcessTree.end(root, Optional::empty, world, world.clock, Duration.ZERO, 0));
    }

}
