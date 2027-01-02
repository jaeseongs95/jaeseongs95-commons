// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.TimeBudget;
import io.github.jaeseongs95.commons.files.FileLocks;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.test.ForeignAccess;

/** Starting, replacing, stopping and calling the program of a state folder, with a program of the test and a clock of the test. */
@VeridgerKind("UNIT")
class ResidentSupervisorTest {

    private static final String BUILD = "1-3-new";
    private static final Duration WAIT = Duration.ofSeconds(10);

    @TempDir
    Path home;

    private final FakeTicker ticker = new FakeTicker();
    private final FakeProcesses processes = new FakeProcesses();
    private final List<List<String>> commands = new ArrayList<>();
    private final AtomicReference<Map<String, String>> environment = new AtomicReference<>(Map.of());
    private final List<TestAddress> stopped = new ArrayList<>();
    private long nextPid = 100;
    /** What the started program does. */
    private Starting starting = Starting.READY;

    /** What a program does that is asked to stop. */
    private Stopping stopping = Stopping.ENDS;
    /** The clock of the supervisor: the one of the test, or one that a test wraps around it. */
    private Ticker clock = ticker;
    private final AtomicReference<@Nullable Path> startedIn = new AtomicReference<>();

    private enum Stopping {
        ENDS, REFUSES, STAYS
    }

    private enum Starting {
        READY, NEVER_READY, ENDS_AT_ONCE
    }

    /** A book that looks at the startup lock when the address is removed. */
    private final class WatchedBook extends MemoryBook {

        boolean removedUnderTheLock;

        @Override
        public void remove() throws IOException {
            removedUnderTheLock = isStartupLocked();
            super.remove();
        }
    }

    private final WatchedBook book = new WatchedBook();
    private boolean stoppedUnderTheLock;
    /** The address that another program publishes while one is asked to stop. */
    private @Nullable TestAddress publishedWhileStopping;

    private Path state() {
        return home.resolve(".state").resolve("key");
    }

    private Path startupLock() {
        return state().resolve("startup.lock");
    }

    private Path copyRoot() {
        return home.resolve(".state").resolve("runtime");
    }

    private boolean isStartupLocked() throws IOException {
        try (Closeable _ = FileLocks.lock(startupLock(), Duration.ZERO)) {
            return false;
        } catch (FileLocks.Busy held) {
            return true;
        }
    }

    private ResidentSupervisor<TestAddress> supervisor() throws IOException {
        Path jar = Files.writeString(home.resolve("source.jar"), "jar");
        ResidentSupervisor.Launch launch = new ResidentSupervisor.Launch(jar, home, copyRoot(), "program.jar", BUILD,
                (copy, _) -> List.of("java", "-jar", copy.toString()), Map.of("KEPT", "1", "Secret_Token", "2"), Set.of("SECRET_TOKEN"), home,
                state().resolve("program.log"));
        DetachedProcess.Starter starter = (command, variables, directory, _) -> {
            commands.add(command);
            startedIn.set(directory);
            environment.set(variables);
            long pid = nextPid++;
            if (starting != Starting.ENDS_AT_ONCE) {
                processes.add(pid);
            }
            if (starting == Starting.READY) {
                book.address.set(new TestAddress(1, pid, 1, BUILD));
            }
            return new DetachedProcess.Started() {
                @Override
                public boolean isAlive() {
                    return processes.live.contains(pid);
                }

                @Override
                public int exitValue() {
                    return 3;
                }

                @Override
                public void close() {
                    // nothing is held
                }
            };
        };
        ResidentSupervisor.Stopper<TestAddress> stopper = (address, _) -> {
            try {
                stoppedUnderTheLock = isStartupLocked();
            } catch (IOException failure) {
                throw new ResidentException("the lock cannot be looked at", failure);
            }
            stopped.add(address);
            if (stopping == Stopping.REFUSES) {
                throw new ResidentException("refused");
            }
            if (stopping == Stopping.ENDS) {
                processes.end(address.pid());
            }
            if (publishedWhileStopping != null) {
                book.address.set(publishedWhileStopping);
            }
        };
        return new ResidentSupervisor<>(new ResidentSupervisor.Wording("the program", "the call ran out of its time"), startupLock(),
                new FileProtection.Unprotected(), launch, new ResidentSupervisor.Timing(WAIT, Duration.ofSeconds(5), Duration.ofMillis(20)),
                new ResidentFinder<>(book, processes, false), processes, book, stopper, clock, starter);
    }

    private TestAddress running(String build) {
        TestAddress address = new TestAddress(1, nextPid++, 1, build);
        processes.add(address.pid());
        book.address.set(address);
        return address;
    }

    // TODO-CASE A start makes the state folder and the copy, runs the copy with the environment without the removed variables, and gives the published address.
    @Test
    @DisplayName("a start runs the copy and gives its address")
    void aStartRunsTheCopy() throws Exception {
        TestAddress address = supervisor().ensureRunning(WAIT);

        assertThat(address).isEqualTo(book.address.get());
        Path copy = copyRoot().resolve(BUILD).resolve("program.jar");
        assertThat(commands).containsExactly(List.of("java", "-jar", copy.toString()));
        assertThat(copy).hasContent("jar");
        assertThat(environment.get()).containsExactly(Map.entry("KEPT", "1"));
        assertThat(state().resolve("program.log")).exists();
        assertThat(startedIn.get()).isEqualTo(home);
        assertThat(isStartupLocked()).as("the lock is released").isFalse();
    }

    // TODO-CASE A live program of this build is used and nothing is started.
    @Test
    @DisplayName("a program that runs is used")
    void aRunningProgramIsUsed() throws Exception {
        TestAddress running = running(BUILD);

        assertThat(supervisor().ensureRunning(WAIT)).isEqualTo(running);
        assertThat(commands).isEmpty();
    }

    // TODO-CASE A program of another build is asked to stop and replaced, its address removed under the startup lock, and its copies pruned.
    @Test
    @DisplayName("another build is replaced")
    void anotherBuildIsReplaced() throws Exception {
        Path old = Files.createDirectories(copyRoot().resolve("1-3-old"));
        Files.writeString(old.resolve("program.jar"), "old");
        TestAddress other = running("1-3-old");

        TestAddress address = supervisor().ensureRunning(WAIT);

        assertThat(stopped).containsExactly(other);
        assertThat(address.build()).isEqualTo(BUILD);
        assertThat(old).doesNotExist();
    }

    // TODO-CASE A start beside another build keeps the copies of the other builds.
    @Test
    @DisplayName("a start beside another keeps the copies")
    void aStartBesideAnotherKeepsTheCopies() throws Exception {
        Path old = Files.createDirectories(copyRoot().resolve("1-3-old"));

        supervisor().ensureRunningBesideAnother(WAIT);

        assertThat(old).exists();
    }

    // TODO-CASE A program that ends while starting is told with its exit code and log.
    @Test
    @DisplayName("a program that ends while starting")
    void aProgramThatEndsWhileStarting() throws Exception {
        starting = Starting.ENDS_AT_ONCE;

        assertThatThrownBy(() -> supervisor().ensureRunning(WAIT)).isInstanceOf(ResidentException.class)
                .hasMessageContaining("ended while starting (exit code 3)").hasMessageContaining("program.log");
    }

    // TODO-CASE A program that does not get ready is left running, and the wait ends with its limit.
    @Test
    @DisplayName("a program that is not ready in time goes on")
    void aProgramThatIsNotReadyGoesOn() throws Exception {
        starting = Starting.NEVER_READY;

        assertThatThrownBy(() -> supervisor().ensureRunning(WAIT)).isInstanceOf(ResidentException.class)
                .hasMessageContaining("did not get ready in time");
        assertThat(processes.destroyed).isEmpty();
        assertThat(ticker.nanoTime()).isGreaterThanOrEqualTo(WAIT.toNanos());
    }

    // TODO-CASE A call that finds the startup lock held until its wait ends says that another call is starting the program.
    @Test
    @DisplayName("a start by another call is waited for")
    void aStartByAnotherCall() throws Exception {
        ResidentSupervisor<TestAddress> supervisor = supervisor();
        supervisor.ensureRunning(WAIT);
        processes.live.clear();
        try (Closeable _ = FileLocks.lock(startupLock(), Duration.ZERO)) {
            assertThatThrownBy(() -> supervisor.ensureRunning(WAIT)).isInstanceOf(ResidentException.class).hasMessageContaining("being started by another call");
        }
        assertThat(commands).hasSize(1);
    }

    // TODO-CASE A request that the program did not take goes once to the next program, after the first is gone.
    @Test
    @DisplayName("a request that was not taken is sent once more")
    void aRequestThatWasNotTakenIsSentOnce() throws Exception {
        TestAddress first = running(BUILD);
        List<Long> asked = new ArrayList<>();

        long answered = supervisor().call((address, _) -> {
            asked.add(address.pid());
            if (address.equals(first)) {
                processes.end(first.pid());
                throw new ResidentUnreachableException("gone");
            }
            return address.pid();
        }, TimeBudget.after(WAIT, ticker));

        assertThat(asked).containsExactly(first.pid(), answered);
        assertThat(commands).hasSize(1);
    }

    // TODO-CASE A program that refused a request and does not end is ended before the request goes on.
    @Test
    @DisplayName("a program that refuses and stays is ended")
    void aProgramThatStaysIsEnded() throws Exception {
        TestAddress first = running(BUILD);

        supervisor().call((address, _) -> {
            if (address.equals(first)) {
                throw new ResidentUnreachableException("refused");
            }
            return address;
        }, TimeBudget.none());

        assertThat(processes.destroyed).containsExactly(first.pid());
    }

    // TODO-CASE A budget that ends while a refusing program is still there ends the call and destroys nothing.
    @Test
    @DisplayName("a call out of time destroys nothing")
    void aCallOutOfTimeDestroysNothing() throws Exception {
        running(BUILD);

        assertThatThrownBy(() -> supervisor().call((_, _) -> {
            throw new ResidentUnreachableException("refused");
        }, TimeBudget.after(Duration.ofSeconds(1), ticker))).isInstanceOf(ResidentException.class).hasMessageStartingWith("the call ran out of its time; ");
        assertThat(processes.destroyed).isEmpty();
    }

    // TODO-CASE A failure other than a request that was not taken is not sent again.
    @Test
    @DisplayName("another failure is not sent again")
    void anotherFailureIsNotSentAgain() throws Exception {
        running(BUILD);
        AtomicInteger asked = new AtomicInteger();

        assertThatThrownBy(() -> supervisor().call((_, _) -> {
            asked.incrementAndGet();
            throw new IOException("broke off");
        }, TimeBudget.none())).isInstanceOf(IOException.class);
        assertThat(asked).hasValue(1);
    }

    // TODO-CASE A call whose budget is spent before it finds a program starts none.
    @Test
    @DisplayName("a spent budget starts nothing")
    void aSpentBudgetStartsNothing() throws Exception {
        assertThatThrownBy(() -> supervisor().call((address, _) -> address, TimeBudget.after(Duration.ZERO, ticker)))
                .isInstanceOf(ResidentException.class).hasMessageStartingWith("the call ran out of its time; ");
        assertThat(commands).isEmpty();
    }

    // TODO-CASE A call beside another starts a program when none runs, keeps the copies of the other builds and sends the request once.
    @Test
    @DisplayName("a call beside another starts a program")
    void aCallBesideAnotherStartsAProgram() throws Exception {
        Path old = Files.createDirectories(copyRoot().resolve("1-3-old"));
        List<TestAddress> asked = new ArrayList<>();

        supervisor().callBesideAnother((address, _) -> asked.add(address), TimeBudget.none());

        assertThat(asked).containsExactly(book.address.get());
        assertThat(commands).hasSize(1);
        assertThat(old).exists();
    }

    // TODO-CASE A call beside another ends a program that refused the request and still publishes its address, under the startup lock, and sends the request once to the next one.
    @Test
    @DisplayName("a call beside another ends the program that refused")
    void aCallBesideAnotherEndsTheProgramThatRefused() throws Exception {
        Path old = Files.createDirectories(copyRoot().resolve("1-3-old"));
        TestAddress first = running(BUILD);
        List<Long> asked = new ArrayList<>();

        long answered = supervisor().callBesideAnother((address, _) -> {
            asked.add(address.pid());
            if (address.equals(first)) {
                throw new ResidentUnreachableException("refused");
            }
            return address.pid();
        }, TimeBudget.after(WAIT, ticker));

        assertThat(asked).containsExactly(first.pid(), answered);
        assertThat(stopped).containsExactly(first);
        assertThat(stoppedUnderTheLock).isTrue();
        assertThat(book.removedUnderTheLock).isTrue();
        assertThat(ticker.nanoTime()).as("no wait before it is asked to stop").isZero();
        assertThat(commands).hasSize(1);
        assertThat(old).exists();
        assertThat(isStartupLocked()).isFalse();
    }

    // TODO-CASE A call beside another asks nothing to stop when the program that refused has left its address.
    @Test
    @DisplayName("a call beside another leaves a program that is gone")
    void aCallBesideAnotherAfterTheProgramLeft() throws Exception {
        TestAddress first = running(BUILD);

        TestAddress answered = supervisor().callBesideAnother((address, _) -> {
            if (address.equals(first)) {
                processes.end(first.pid());
                throw new ResidentUnreachableException("gone");
            }
            return address;
        }, TimeBudget.none());

        assertThat(answered).isNotEqualTo(first);
        assertThat(stopped).isEmpty();
        assertThat(commands).hasSize(1);
    }

    // TODO-CASE A call beside another sends the request twice at most.
    @Test
    @DisplayName("a call beside another gives up after the second refusal")
    void aCallBesideAnotherSendsTwiceAtMost() throws Exception {
        running(BUILD);
        AtomicInteger asked = new AtomicInteger();

        assertThatThrownBy(() -> supervisor().callBesideAnother((_, _) -> {
            asked.incrementAndGet();
            throw new ResidentUnreachableException("refused");
        }, TimeBudget.none())).isInstanceOf(ResidentUnreachableException.class);

        assertThat(asked).hasValue(2);
        assertThat(commands).hasSize(1);
    }

    // TODO-CASE A call beside another whose budget is spent by the refusal ends nothing.
    @Test
    @DisplayName("a call beside another out of time ends nothing")
    void aCallBesideAnotherOutOfTimeEndsNothing() throws Exception {
        TestAddress first = running(BUILD);

        assertThatThrownBy(() -> supervisor().callBesideAnother((_, _) -> {
            ticker.sleep(WAIT.toMillis());
            throw new ResidentUnreachableException("refused");
        }, TimeBudget.after(WAIT, ticker))).isInstanceOf(ResidentException.class).hasMessageStartingWith("the call ran out of its time; ");

        assertThat(stopped).isEmpty();
        assertThat(processes.destroyed).isEmpty();
        assertThat(book.address.get()).isEqualTo(first);
    }

    // TODO-CASE A call beside another ends nothing while another call holds the startup lock.
    @Test
    @DisplayName("a call beside another waits for the startup lock")
    void aCallBesideAnotherWaitsForTheStartupLock() throws Exception {
        TestAddress first = running(BUILD);
        ResidentSupervisor<TestAddress> supervisor = supervisor();
        Files.createDirectories(state());
        Files.createFile(startupLock());

        try (Closeable _ = FileLocks.lock(startupLock(), Duration.ZERO)) {
            assertThatThrownBy(() -> supervisor.callBesideAnother((_, _) -> {
                throw new ResidentUnreachableException("refused");
            }, TimeBudget.none())).isInstanceOf(ResidentException.class).hasMessageContaining("being started by another call");
        }

        assertThat(stopped).isEmpty();
        assertThat(book.address.get()).isEqualTo(first);
    }

    // TODO-CASE An older build that refuses to stop, or says yes and stays, is ended by force.
    @ParameterizedTest
    @EnumSource(value = Stopping.class, names = {"REFUSES", "STAYS"})
    @DisplayName("an older build that does not stop is ended by force")
    void anOlderBuildIsEndedByForce(Stopping how) throws Exception {
        stopping = how;
        TestAddress other = running("1-3-old");

        TestAddress address = supervisor().ensureRunning(Duration.ofSeconds(60));

        assertThat(processes.destroyed).containsExactly(other.pid());
        assertThat(address.build()).isEqualTo(BUILD);
    }

    // TODO-CASE An older build that is still ending when the deadline of the start is reached is neither forgotten nor pruned, and no program is started beside it.
    @Test
    @DisplayName("a replacement ends with the deadline")
    void aReplacementEndsWithTheDeadline() throws Exception {
        Path old = Files.createDirectories(copyRoot().resolve("1-3-old"));
        TestAddress other = running("1-3-old");
        stopping = Stopping.STAYS;
        processes.stubborn.add(other.pid());

        assertThatThrownBy(() -> supervisor().ensureRunning(Duration.ofSeconds(1))).isInstanceOf(ResidentException.class)
                .hasMessageContaining("of another build (pid " + other.pid() + ") did not end in time");

        assertThat(commands).isEmpty();
        assertThat(book.address.get()).isEqualTo(other);
        assertThat(old).exists();
    }

    // TODO-CASE A program that survives its forced end is told, and its address stays.
    @Test
    @DisplayName("stop of a program that survives")
    void aProgramThatSurvivesStop() throws Exception {
        TestAddress running = running(BUILD);
        stopping = Stopping.STAYS;
        processes.stubborn.add(running.pid());

        assertThatThrownBy(() -> supervisor().stop(WAIT)).isInstanceOf(ResidentException.class)
                .hasMessageContaining("did not exit after stop and forced termination");
        assertThat(book.address.get()).isEqualTo(running);
    }

    // TODO-CASE A start that waits for the one that holds the lock gives the address that one publishes, and starts nothing.
    @Test
    @DisplayName("the address of the lock holder is used")
    void theAddressOfTheLockHolderIsUsed() throws Exception {
        clock = new Ticker() {
            @Override
            public long nanoTime() {
                return ticker.nanoTime();
            }

            @Override
            public void sleep(long millis) {
                ticker.sleep(millis);
            }

            @Override
            public Closeable awaitLock(Path file, long millis) throws IOException {
                // the other starter publishes while this one waits
                if (file.equals(startupLock())) {
                    running(BUILD);
                }
                return ticker.awaitLock(file, millis);
            }
        };

        assertThat(supervisor().ensureRunning(WAIT)).isEqualTo(book.address.get());
        assertThat(commands).isEmpty();
    }

    // TODO-CASE An interrupt while a start is waited for ends the wait with a failure and keeps the interrupt.
    @Test
    @DisplayName("an interrupted wait is a failure")
    void anInterruptedWait() throws Exception {
        starting = Starting.NEVER_READY;
        clock = new Ticker() {
            @Override
            public long nanoTime() {
                return ticker.nanoTime();
            }

            @Override
            public void sleep(long millis) throws InterruptedException {
                throw new InterruptedException();
            }

            @Override
            public Closeable awaitLock(Path file, long millis) throws IOException {
                return ticker.awaitLock(file, millis);
            }
        };

        try {
            assertThatThrownBy(() -> supervisor().ensureRunning(WAIT)).isInstanceOf(ResidentException.class)
                    .hasMessageContaining("interrupted while waiting");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            // the flag is the test's own to clear
            assertThat(Thread.interrupted()).isTrue();
        }
    }

    // TODO-CASE A state folder that cannot be made is told as a program that cannot be started.
    @Test
    @DisplayName("a folder that cannot be made")
    void aFolderThatCannotBeMade() throws Exception {
        Files.writeString(home.resolve(".state"), "not a folder");

        assertThatThrownBy(() -> supervisor().ensureRunning(WAIT)).isInstanceOf(ResidentException.class)
                .hasMessageStartingWith("the program cannot be started: ");
        assertThat(commands).isEmpty();
    }

    // TODO-CASE No program is started where another account can change a folder between the home and the state folder, and the refusal names the folder.
    @Test
    @DisplayName("a folder that another account can change")
    void aFolderThatAnotherAccountCanChange() throws Exception {
        assumeTrue(ForeignAccess.supported(home), "another account is kept out by permissions or ACLs");
        Path open = Files.createDirectory(home.resolve(".state"));
        ForeignAccess.grantReadWrite(open);

        assertThatThrownBy(() -> supervisor().ensureRunning(WAIT)).isInstanceOf(ResidentException.class)
                .hasMessageContaining(open.toString()).hasMessageContaining("another account can change it");
        assertThat(commands).isEmpty();
    }

    // TODO-CASE Stop asks the program and removes the address while it holds the startup lock.
    @Test
    @DisplayName("stop removes the address under the startup lock")
    void stopRemovesTheAddressUnderTheLock() throws Exception {
        TestAddress running = running("1-3-old");

        supervisor().stop(WAIT);

        assertThat(stopped).containsExactly(running);
        assertThat(stoppedUnderTheLock).isTrue();
        assertThat(book.removedUnderTheLock).isTrue();
        assertThat(book.address.get()).isNull();
    }

    // TODO-CASE Stop leaves an address that another program has published while the old one ended.
    @Test
    @DisplayName("stop leaves the address of a newer program")
    void stopLeavesTheAddressOfANewerProgram() throws Exception {
        running(BUILD);
        publishedWhileStopping = new TestAddress(2, 999, 1, BUILD);

        supervisor().stop(WAIT);

        assertThat(book.address.get()).isEqualTo(publishedWhileStopping);
    }

    // TODO-CASE Stop leaves the program and its address alone while a start holds the startup lock.
    @Test
    @DisplayName("stop waits for the startup lock")
    void stopWaitsForTheStartupLock() throws Exception {
        TestAddress running = running(BUILD);
        ResidentSupervisor<TestAddress> supervisor = supervisor();
        Files.createDirectories(state());
        Files.createFile(startupLock());

        try (Closeable _ = FileLocks.lock(startupLock(), Duration.ZERO)) {
            assertThatThrownBy(() -> supervisor.stop(Duration.ZERO)).isInstanceOf(ResidentException.class).hasMessageContaining("was not stopped");
        }

        assertThat(stopped).isEmpty();
        assertThat(book.address.get()).isEqualTo(running);
    }

    // TODO-CASE Stop without a program does nothing and makes nothing.
    @Test
    @DisplayName("stop without a program")
    void stopWithoutAProgram() throws Exception {
        supervisor().stop(WAIT);

        assertThat(state()).doesNotExist();
    }
}
