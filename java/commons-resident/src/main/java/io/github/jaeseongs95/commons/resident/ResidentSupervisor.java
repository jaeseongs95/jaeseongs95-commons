// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.TimeBudget;
import io.github.jaeseongs95.commons.files.FileLocks;
import io.github.jaeseongs95.commons.files.PathProtection;

/**
 * Starts the resident program of a state folder when there is none, replaces it when it is of another build, stops it, and carries calls to it.
 *
 * <p>Many clients can find no program at the same moment; exactly one starts it. The state folder has the startup lock: the client that holds it starts the program and waits
 * until its address shows it ready. Nobody starts a program before looking again under the lock, so clients that come after the winner is done find it ready and start nothing.
 * A process that ends releases its lock, so a client that was killed in the middle leaves none behind. The program itself holds the lock of its instance for its whole life
 * ({@link ResidentPublication}).
 *
 * <p>The program is started from a copy ({@link ProgramCopy}) and detached ({@link DetachedProcess}), under the lock of the root of the copies, which is held until the program
 * is ready or has ended. It outlives the client. Nothing ends a program because it is slow to start: a client that is out of time gives up waiting and the program goes on.
 *
 * <p>An address is removed only under the startup lock, and only while it still names the program that has ended, so a program that is started meanwhile does not lose the
 * address it publishes.
 *
 * @param <A> the address
 */
public final class ResidentSupervisor<A extends ProgramAddress> {

    /**
     * How the messages name things.
     *
     * @param program how the program is called, such as {@code "the background program"}
     * @param callOutOfTime the message of a call whose budget is spent; how to try again is added behind a semicolon
     */
    public record Wording(String program, String callOutOfTime) {
    }

    /**
     * What is started.
     *
     * @param jar the program file that is copied
     * @param home the folder of the account below which the state folder and the copies are
     * @param copyRoot the folder of the copies; each build has a folder of its own in it
     * @param fileName the file name of the copy
     * @param build the build of {@code jar} ({@link BuildIdentity})
     * @param command the command that runs a copy
     * @param environment the environment of the program
     * @param removedVariables names of variables the program does not get, in any case
     * @param workingDirectory the working directory of the program
     * @param logFile where the output of the program goes
     */
    public record Launch(Path jar, Path home, Path copyRoot, String fileName, String build, Command command, Map<String, String> environment,
            Set<String> removedVariables, Path workingDirectory, Path logFile) {

        /** Copies the map and the set. */
        public Launch {
            environment = Map.copyOf(environment);
            removedVariables = Set.copyOf(removedVariables);
        }
    }

    /** The command of a program that runs from a copy. */
    @FunctionalInterface
    public interface Command {

        /**
         * The program and its arguments.
         *
         * @param copy the copy of the program file
         * @param sessionOfItsOwn whether the program gets a session of its own, and so has no desktop
         * @return the command
         */
        List<String> of(Path copy, boolean sessionOfItsOwn);
    }

    /**
     * The waits.
     *
     * @param startWait how long a call waits for a start at most
     * @param goneWait how long a program that is asked to end, or that refused a call, is waited for until it is gone
     * @param poll the pause between two looks at what is waited for
     */
    public record Timing(Duration startWait, Duration goneWait, Duration poll) {
    }

    /**
     * Asks a program to end.
     *
     * @param <A> the address
     */
    @FunctionalInterface
    public interface Stopper<A extends ProgramAddress> {

        /**
         * Asks the program of the address to end; it answers before it ends.
         *
         * @param address the program
         * @param limit the time there is
         * @throws ResidentException when it does not take the request; it is then ended by force
         */
        void stop(A address, TimeBudget limit) throws ResidentException;
    }

    /**
     * One request to a running program.
     *
     * @param <A> the address
     * @param <T> what it gives
     */
    @FunctionalInterface
    public interface Exchange<A extends ProgramAddress, T> {

        /**
         * Sends the request.
         *
         * @param address the program
         * @param budget the time of the call
         * @return the result
         * @throws ResidentUnreachableException when the program has not taken the request, which is then sent to the next program
         * @throws ResidentException when the request fails otherwise
         * @throws IOException when the exchange broke off
         */
        T with(A address, TimeBudget budget) throws ResidentException, IOException;
    }

    private final Wording wording;
    private final Path startupLock;
    private final PathProtection protection;
    private final Launch launch;
    private final Timing timing;
    private final ResidentFinder<A> finder;
    private final AddressBook<A> book;
    private final Stopper<A> stopper;
    private final Ticker ticker;
    private final DetachedProcess.Starter starter;
    private final ProcessControl processes;
    private final ResidentEnd ending;

    /**
     * A supervisor of the program of one state folder.
     *
     * @param wording how the messages name things
     * @param startupLock the lock file of the starts; its folder is the state folder
     * @param protection who may use what is made
     * @param launch what is started
     * @param timing the waits
     * @param finder finds the program
     * @param processes the processes of the host ({@link ProcessControl#system()})
     * @param book the address, to remove it once the program has ended
     * @param stopper asks a program to end
     * @param ticker the clock ({@link Ticker#SYSTEM})
     * @param starter starts the program ({@link DetachedProcess#system()})
     */
    public ResidentSupervisor(Wording wording, Path startupLock, PathProtection protection, Launch launch, Timing timing, ResidentFinder<A> finder,
            ProcessControl processes, AddressBook<A> book, Stopper<A> stopper, Ticker ticker, DetachedProcess.Starter starter) {
        this.wording = Objects.requireNonNull(wording, "wording");
        this.startupLock = Objects.requireNonNull(startupLock, "startupLock");
        this.protection = Objects.requireNonNull(protection, "protection");
        this.launch = Objects.requireNonNull(launch, "launch");
        this.timing = Objects.requireNonNull(timing, "timing");
        this.finder = Objects.requireNonNull(finder, "finder");
        this.processes = Objects.requireNonNull(processes, "processes");
        this.book = Objects.requireNonNull(book, "book");
        this.stopper = Objects.requireNonNull(stopper, "stopper");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.starter = Objects.requireNonNull(starter, "starter");
        this.ending = new ResidentEnd(wording.program(), processes, timing.goneWait().toMillis(), timing.poll().toMillis(), ticker);
    }

    /**
     * The address of a live program that the client uses: the one that runs, or one that this call starts or waits for. The copies of the other builds are removed.
     *
     * @param wait how long to wait for the start, from now
     * @return the address
     * @throws ResidentException when it cannot be started or is not ready in time
     */
    public A ensureRunning(Duration wait) throws ResidentException {
        return ensureRunning(wait, true);
    }

    /**
     * {@link #ensureRunning} for a program that runs beside one of another build that goes on running from its copy, so the copies of the other builds stay.
     *
     * @param wait how long to wait for the start, from now
     * @return the address
     * @throws ResidentException when it cannot be started or is not ready in time
     */
    public A ensureRunningBesideAnother(Duration wait) throws ResidentException {
        return ensureRunning(wait, false);
    }

    /**
     * Does nothing when a program that the client uses runs already, and otherwise {@link #ensureRunning}.
     *
     * @param wait how long to wait for a start
     * @throws ResidentException when it cannot be started or is not ready in time
     * @throws IOException when the address cannot be read
     */
    public void start(Duration wait) throws ResidentException, IOException {
        if (!(finder.find(launch.build()) instanceof ResidentFinder.Lookup.Usable<A>)) {
            ensureRunning(wait);
        }
    }

    /**
     * A request to the program within a budget. The program is started when none runs. A program that has not taken the request is waited for until it is gone, and the request
     * goes to the next one; a request that a program has taken is never sent again.
     *
     * @param <T> what the request gives
     * @param exchange the request
     * @param budget the time of the whole call
     * @return what the request gives
     * @throws ResidentException when no program takes the request within the budget, or the request fails
     * @throws IOException when the address cannot be read, or the exchange broke off
     */
    public <T> T call(Exchange<A, T> exchange, TimeBudget budget) throws ResidentException, IOException {
        return call(exchange, budget, true);
    }

    /**
     * {@link #call} for a program that runs beside one of another build that goes on running from its copy: a program that is started keeps the copies of the other builds
     * ({@link #ensureRunningBesideAnother}). A program that has not taken the request and still publishes its address is not waited for first: it is asked to stop, ended by force
     * if it does not, and its address is removed, under the startup lock. One that has left its address is waited for until it is gone, as by {@link #call}. The request then goes
     * once to the next program.
     *
     * @param <T> what the request gives
     * @param exchange the request
     * @param budget the time of the whole call
     * @return what the request gives
     * @throws ResidentException when no program takes the request within the budget, or the request fails
     * @throws IOException when the address or the lock cannot be used, or the exchange broke off
     */
    public <T> T callBesideAnother(Exchange<A, T> exchange, TimeBudget budget) throws ResidentException, IOException {
        return call(exchange, budget, false);
    }

    private <T> T call(Exchange<A, T> exchange, TimeBudget budget, boolean alone) throws ResidentException, IOException {
        A address = running(budget, alone);
        try {
            return exchange.with(address, budget);
        } catch (ResidentUnreachableException notTaken) {
            if (alone) {
                requireGone(address, budget);
            } else {
                endBeside(address, budget);
            }
            return exchange.with(ensureRunning(startWait(budget), alone), budget);
        }
    }

    private void requireGone(A refused, TimeBudget budget) throws ResidentException {
        if (!awaitEndOf(refused, budget)) {
            throw outOfTime();
        }
    }

    /** Ends a program that did not take a call while it is still the published one; another one that has been published meanwhile is left. */
    private void endBeside(A refused, TimeBudget budget) throws ResidentException, IOException {
        Duration wait = startWait(budget);
        makeStartupLock();
        Closeable lock;
        try {
            lock = awaitStartupLock(wait.toMillis());
        } catch (FileLocks.Busy stillStarting) {
            throw startedByAnother(stillStarting);
        }
        try (lock) {
            if (finder.isAt(refused)) {
                retire(refused, budget);
                return;
            }
        }
        requireGone(refused, budget);
    }

    /**
     * Ends the program of the state folder, if there is one, whatever its build: it is asked to stop, ended by force if it does not, and its address is removed. All of that is
     * done under the startup lock.
     *
     * @param lockWait how long to wait for a start that is under way
     * @throws ResidentException when the program does not end, or a start holds the lock for longer
     * @throws IOException when the address or the lock cannot be used
     */
    public void stop(Duration lockWait) throws ResidentException, IOException {
        if (present() == null) {
            return;
        }
        makeStartupLock();
        Closeable lock;
        try {
            lock = awaitStartupLock(lockWait.toMillis());
        } catch (FileLocks.Busy stillStarting) {
            throw new ResidentException(wording.program() + " is being started by another call and was not stopped; " + retryHint(), stillStarting);
        }
        try (lock) {
            A there = present();
            if (there != null) {
                retire(there, TimeBudget.none());
            }
        }
    }

    private @Nullable A present() throws IOException {
        ResidentFinder.Lookup<A> found = finder.find(launch.build());
        if (found instanceof ResidentFinder.Lookup.Usable<A>(A address)) {
            return address;
        }
        return found instanceof ResidentFinder.Lookup.OtherBuild<A>(A address) ? address : null;
    }

    /** The state folder and the lock file of the starts, made private to their owner; the lock is taken on the file by {@link #awaitStartupLock}. */
    private void makeStartupLock() throws IOException {
        OwnerFolders.createBelow(launch.home(), stateFolder(), protection);
        OwnerFolders.createIfMissing(startupLock, protection);
    }

    private Closeable awaitStartupLock(long millis) throws IOException {
        return ticker.awaitLock(startupLock, millis);
    }

    private A running(TimeBudget budget, boolean alone) throws ResidentException, IOException {
        if (finder.find(launch.build()) instanceof ResidentFinder.Lookup.Usable<A>(A address)) {
            return address;
        }
        return ensureRunning(startWait(budget), alone);
    }

    /** How long a start may be waited for now: the start wait of a call, cut to what is left of the budget. */
    private Duration startWait(TimeBudget budget) throws ResidentException {
        long wait = budget.remainingMillis(timing.startWait().toMillis());
        if (wait <= 0) {
            throw outOfTime();
        }
        return Duration.ofMillis(wait);
    }

    private ResidentException outOfTime() {
        return new ResidentException(wording.callOutOfTime() + "; " + retryHint());
    }

    /** What the user can do when a start or a call ran out of time. */
    private String retryHint() {
        return "try the call again in a few seconds (the log of " + wording.program() + " is " + launch.logFile() + ")";
    }

    private Path stateFolder() {
        return Objects.requireNonNull(startupLock.getParent(), "the startup lock is in a folder");
    }

    private A ensureRunning(Duration wait, boolean alone) throws ResidentException {
        TimeBudget end = TimeBudget.from(ticker.nanoTime(), wait, ticker);
        try {
            makeStartupLock();
            if (finder.find(launch.build()) instanceof ResidentFinder.Lookup.Usable<A>(A address)) {
                return address;
            }
            // another call that is starting the program lets go of the lock once its program is ready (or failed to start): the wait sleeps until then, and the start below
            // finds that program before it starts one
            Closeable lock;
            try {
                lock = awaitStartupLock(Math.max(0, end.remainingMillis(Long.MAX_VALUE)));
            } catch (FileLocks.Busy stillStarting) {
                throw startedByAnother(stillStarting);
            }
            try (lock) {
                return startUnderLock(end, alone);
            }
        } catch (IOException failure) {
            throw new ResidentException(wording.program() + " cannot be started: " + failure.getMessage(), failure);
        }
    }

    private ResidentException startedByAnother(FileLocks.Busy stillStarting) {
        return new ResidentException(wording.program() + " is being started by another call and was not ready in time; it goes on starting: " + retryHint(), stillStarting);
    }

    private A startUnderLock(TimeBudget end, boolean alone) throws IOException, ResidentException {
        ResidentFinder.Lookup<A> found = finder.find(launch.build());
        if (found instanceof ResidentFinder.Lookup.Usable<A>(A address)) {
            return address;
        }
        if (found instanceof ResidentFinder.Lookup.OtherBuild<A>(A address)) {
            retire(address, end);
        }
        ProgramCopy copies = new ProgramCopy(launch.home(), protection, ticker);
        Closeable rootLock;
        try {
            rootLock = copies.lock(launch.copyRoot(), Duration.ofMillis(Math.max(0, end.remainingMillis(Long.MAX_VALUE))));
        } catch (FileLocks.Busy stillStarting) {
            throw startedByAnother(stillStarting);
        }
        try (rootLock) {
            Path copy = copies.install(launch.jar(), launch.copyRoot().resolve(launch.build()), launch.fileName());
            if (alone) {
                copies.pruneOtherBuilds(launch.copyRoot(), launch.build());
            }
            OwnerFolders.createIfMissing(launch.logFile(), protection);
            return startAndAwait(copy, end);
        }
    }

    private A startAndAwait(Path copy, TimeBudget end) throws IOException, ResidentException {
        List<String> command = launch.command().of(copy, DetachedProcess.startsSessionOfItsOwn());
        try (DetachedProcess.Started started = starter.start(command, environment(), launch.workingDirectory(), launch.logFile())) {
            while (!end.passed()) {
                if (finder.find(launch.build()) instanceof ResidentFinder.Lookup.Usable<A>(A address)) {
                    return address;
                }
                if (!started.isAlive()) {
                    throw new ResidentException(wording.program() + " ended while starting (exit code " + started.exitValue() + "); its log is " + launch.logFile());
                }
                ending.pause();
            }
            throw new ResidentException(wording.program() + " did not get ready in time; it goes on starting: " + retryHint());
        }
    }

    private Map<String, String> environment() {
        Map<String, String> environment = new HashMap<>(launch.environment());
        environment.keySet().removeIf(this::isRemoved);
        return environment;
    }

    private boolean isRemoved(String name) {
        // some systems do not regard the case of a name
        for (String removed : launch.removedVariables()) {
            if (removed.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Waits until a program that did not take a call is gone. One that is still alive after the whole wait is not ending, it is broken, so it is ended.
     *
     * @return false when the budget ended the wait: the program may still be ending, and nothing is ended for want of time
     */
    private boolean awaitEndOf(A refused, TimeBudget limit) throws ResidentException {
        ResidentEnd.GoneWait gone = ending.await(refused, limit);
        if (gone == ResidentEnd.GoneWait.WAITED_IN_FULL) {
            processes.destroy(refused);
            ending.await(refused, limit);
        }
        return gone != ResidentEnd.GoneWait.OUT_OF_TIME;
    }

    /** Asks the program to stop, ends it by force if it is still alive, and removes its address; the caller holds the startup lock. */
    private void retire(A old, TimeBudget limit) throws IOException, ResidentException {
        if (limit.passed()) {
            throw notEndedInTime(old);
        }
        try {
            stopper.stop(old, limit);
        } catch (ResidentException refused) {
            // it did not take the request (it is ending, hung, or returned an error): the process itself is ended below
            processes.destroy(old);
        }
        ResidentEnd.GoneWait gone = ending.await(old, limit);
        if (gone != ResidentEnd.GoneWait.GONE) {
            processes.destroy(old);
            gone = ending.await(old, limit);
        }
        if (gone == ResidentEnd.GoneWait.OUT_OF_TIME) {
            throw notEndedInTime(old);
        }
        if (gone == ResidentEnd.GoneWait.WAITED_IN_FULL) {
            throw new ResidentException(wording.program() + " (pid " + old.pid() + ") did not exit after stop and forced termination");
        }
        removeAddressOf(old);
    }

    /** Takes away the address of the program that has ended, and leaves one that another program has published meanwhile. */
    private void removeAddressOf(A old) throws IOException {
        Optional<A> published = book.read();
        if (published.isEmpty() || published.orElseThrow().pid() == old.pid() && published.orElseThrow().processStart() == old.processStart()) {
            book.remove();
        }
    }

    private ResidentException notEndedInTime(A old) {
        String which = launch.build().equals(old.build()) ? "" : " of another build";
        return new ResidentException(wording.program() + which + " (pid " + old.pid() + ") did not end in time; " + retryHint());
    }
}
