// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The ledger of the heaps, with real files and real file locks, and for what only another process can show, real processes ({@link Requester}). Cases:
 *
 * <pre>
 * Case                                         Input                                                        Expected
 * order of arrival                    holder 512; large 1792 waits; small 512 arrives later        small waits behind large, though 1024 are free; large first, then small
 * dead head                                    another process waits at the head and is killed              the request behind it is admitted
 * timeout, interrupt, throwing logger          a waiter ends in each of the three ways                      no ticket is left; the next request is admitted
 * admitted build                               build a admitted, build b waits, a asks for its Test         a's Test is granted past b's ticket; b follows when a ends
 * short deadline behind a waiting head         head waits; another request with a short deadline            it fails at its deadline, the head keeps waiting
 * class loaders                                a reservation of one loader, a reserve/close of another      another process is not admitted until the reservation is closed
 * dead holder, live holder                     files nobody holds; a live other process                     not counted and deleted; counted
 * </pre>
 */
@VeridgerKind("INT")
class HeapLedgerTest {
    /** The heap every ledger of these cases gives out. */
    private static final long LIMIT_MIB = 2048;

    @TempDir
    Path folder;

    private final Object signal = new Object();
    private final List<String> messages = new CopyOnWriteArrayList<>();
    private final List<Process> children = new CopyOnWriteArrayList<>();

    private void notifySignal() {
        synchronized (signal) {
            signal.notifyAll();
        }
    }

    private HeapLedger ledger(Duration wait) {
        return new HeapLedger(folder, LIMIT_MIB, wait, Duration.ofMillis(50), message -> {
            messages.add(message);
            notifySignal();
        });
    }

    /**
     * A request for heap in its turn: a build whose maximum claim is its daemon, the way the ledger takes one (the ledger's log and failures name it "<owner> daemon").
     */
    private static HeapLedger.BuildReservation request(HeapLedger ledger, String owner, long mib) throws InterruptedException {
        return ledger.registerBuild(owner, mib, mib);
    }

    /**
     * The threads of the requests that wait in a case. They are the test's own and not the common pool of the JVM: that pool is sized by the processors the JVM sees (a test JVM
     * started with -XX:ActiveProcessorCount=<n> sees n, and CompletableFuture falls back to a thread per task or to a pool of n-1), and a request that waits for a minute must not take
     * one of its places from the other requests of the case.
     */
    private final ExecutorService requests = Executors.newCachedThreadPool();

    @AfterEach
    void endTheChildrenAndTheRequests() throws InterruptedException {
        children.forEach(Process::destroyForcibly);
        // A child holds its lock file in the folder until it has ended, and the folder is deleted after this.
        for (Process child : children) {
            assertTrue(child.waitFor(30, TimeUnit.SECONDS), "a process of the case did not end");
        }
        // A request that still waits (the case failed before it ended) is interrupted and gives its ticket back; the folder is deleted after this.
        requests.shutdownNow();
        assertTrue(requests.awaitTermination(30, TimeUnit.SECONDS), "a request of the case did not end");
    }

    @FunctionalInterface
    private interface Ask<T> {
        T get() throws InterruptedException;
    }

    private <T> CompletableFuture<T> async(Ask<T> ask) {
        CompletableFuture<T> future = CompletableFuture.supplyAsync(() -> {
            try {
                return ask.get();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }, requests);
        future.whenComplete((_, _) -> notifySignal());
        return future;
    }

    /**
     * Waits until the ledger has refused {@code owner} its turn (it logs that the request waits) or the request has ended. The refusal is what the case observes: a request that
     * is granted at once, or fails, is reported as that and does not wait out the limit; the limit only ends a failure.
     */
    private void awaitRefusal(String owner, CompletableFuture<?> request) throws InterruptedException {
        waitUntil(() -> waited(owner) || request.isDone(), 10);
        if (!waited(owner)) {
            String ended;
            try {
                ended = "was granted " + request.getNow(null);
            } catch (CompletionException | CancellationException failure) {
                ended = "failed with " + failure;
            }
            fail("the request of " + owner + " ended without waiting: it " + ended + "; the log: " + messages);
        }
    }

    private boolean waited(String owner) {
        return messages.stream().anyMatch(message -> message.startsWith(owner + " daemon waits"));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0128")
    void twoReservationsWithinTheLimitBothRun() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(5));
        try (HeapLedger.BuildReservation a = request(ledger, "a", 1000); HeapLedger.BuildReservation b = request(ledger, "b", 1048)) {
            assertNotNull(a);
            assertNotNull(b);
            assertEquals(2, reservationFiles(), "both are held at once");
            assertTrue(messages.isEmpty(), "no waiting: " + messages);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0129")
    void aReservationThatPassesTheLimitWaitsUntilTheHolderCloses() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(30));
        HeapLedger.BuildReservation first = request(ledger, "first", 1536);
        CompletableFuture<HeapLedger.BuildReservation> second = async(() -> request(ledger, "second", 1536));
        waitUntil(() -> !messages.isEmpty(), 10);
        assertFalse(second.isDone(), "the second waits while the first holds 1536 of 2048");
        assertTrue(messages.getFirst().contains("first daemon 1536 MiB"), "the log names who holds how much: " + messages.getFirst());
        first.close();
        try (HeapLedger.BuildReservation granted = second.get(10, TimeUnit.SECONDS)) {
            assertNotNull(granted);
            assertEquals(1, reservationFiles(), "the second holds its 1536 now");
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0130")
    void aLargeRequestIsNotOvertakenByLaterSmallOnes() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(30));
        HeapLedger.BuildReservation holder = request(ledger, "holder", 512);
        CompletableFuture<HeapLedger.BuildReservation> large = async(() -> request(ledger, "large", 1792));
        awaitRefusal("large", large);
        CompletableFuture<HeapLedger.BuildReservation> small = async(() -> request(ledger, "small", 512));
        // 1536 are free and the small request needs 512: that it is refused on its first try is the order of arrival, observed, with no time given to it to be wrongly granted.
        awaitRefusal("small", small);
        assertFalse(small.isDone(), "the small request arrived later and must not take the room the large one waits for, though 1024 MiB are free");
        assertFalse(large.isDone(), "the large request needs 1792 and 1536 are free");
        holder.close();
        HeapLedger.BuildReservation largeHeld = large.get(10, TimeUnit.SECONDS);
        assertFalse(small.isDone(), "the large one holds 1792 of 2048: 512 are not free for the small one");
        largeHeld.close();
        small.get(10, TimeUnit.SECONDS).close();
        assertEquals(0, reservationFiles());
        assertEquals(0, ticketFiles());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0131")
    void aDeadHeadOfTheQueueIsSkipped() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(60));
        HeapLedger.BuildReservation holder = request(ledger, "holder", 512);
        External head = new External(1792, "head");
        waitUntil(() -> head.saw("WAITING"), 60);
        CompletableFuture<HeapLedger.BuildReservation> small = async(() -> request(ledger, "small", 512));
        // 1536 are free and the small request needs 512: its refusal on the first try is the live head of the queue being older, observed.
        awaitRefusal("small", small);
        assertFalse(small.isDone(), "the process at the head is alive and older");
        head.kill();
        small.get(20, TimeUnit.SECONDS).close();
        holder.close();
        assertEquals(0, reservationFiles());
        assertEquals(0, ticketFiles());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0132")
    void aWaiterThatTimesOutLeavesNoTicket() throws InterruptedException {
        try (HeapLedger.BuildReservation holder = request(ledger(Duration.ofSeconds(30)), "holder", 1800)) {
            assertNotNull(holder);
            assertThrows(IllegalStateException.class, () -> request(ledger(Duration.ofMillis(300)), "late", 600).close());
            assertEquals(0, ticketFiles(), "the waiter that timed out left its ticket");
        }
        assertNextIsAdmitted();
    }

    @Test
    @VeridgerCase("CF-TC-INT-0133")
    void aWaiterThatIsInterruptedLeavesNoTicket() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(30));
        try (HeapLedger.BuildReservation holder = request(ledger, "holder", 1800)) {
            assertNotNull(holder);
            CountDownLatch exited = new CountDownLatch(1);
            Future<HeapLedger.BuildReservation> interrupted = requests.submit(() -> {
                try {
                    return request(ledger, "interrupted", 600);
                } finally {
                    exited.countDown();
                }
            });
            waitUntil(() -> waited("interrupted"), 10);
            assertEquals(1, ticketFiles(), "a waiter holds one ticket");
            assertTrue(interrupted.cancel(true));
            assertTrue(exited.await(10, TimeUnit.SECONDS), "the interrupted waiter did not exit in time");
            assertEquals(0, ticketFiles(), "the interrupted waiter left its ticket");
        }
        assertNextIsAdmitted();
    }

    /** A request that has the ledger to itself is granted at once: nothing of the requests before it is in its way. */
    private void assertNextIsAdmitted() throws InterruptedException {
        try (HeapLedger.BuildReservation after = request(ledger(Duration.ofSeconds(5)), "after", 600)) {
            assertNotNull(after);
            assertEquals(1, reservationFiles());
        }
        assertEquals(0, ticketFiles());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0134")
    void anInterruptedCallerIsNotAdmittedAndAReleaseKeepsItsInterrupt() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(5));
        boolean interruptLeft;
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> request(ledger, "interrupted", 64).close());
        } finally {
            interruptLeft = Thread.interrupted();
        }
        assertFalse(interruptLeft, "the exception takes the place of the interrupt");

        HeapLedger.BuildReservation build = request(ledger, "build", 64);
        boolean interruptKept;
        Thread.currentThread().interrupt();
        try {
            build.close();
        } finally {
            interruptKept = Thread.interrupted();
        }
        assertTrue(interruptKept, "the caller still learns of its interrupt");
        build.close(); // a second close finds nothing to release

        try (Stream<Path> left = Files.list(folder)) {
            assertEquals(List.of("ledger.lock"), left.map(path -> path.getFileName().toString()).toList());
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0135")
    void aWaitLoggerThatThrowsStillRemovesTheTicket() throws Exception {
        HeapLedger.BuildReservation holder = request(ledger(Duration.ofSeconds(30)), "holder", 1800);
        HeapLedger failing = new HeapLedger(folder, LIMIT_MIB, Duration.ofSeconds(30), Duration.ofMillis(50), _ -> {
            throw new IllegalStateException("logger failed");
        });
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> request(failing, "late", 600).close());
        assertEquals("logger failed", failure.getMessage());
        assertEquals(0, ticketFiles(), "the ticket of the request whose logger failed is still there");
        holder.close();
        try (HeapLedger.BuildReservation after = request(ledger(Duration.ofSeconds(5)), "after", 600)) {
            assertNotNull(after);
            assertEquals(1, reservationFiles(), "the request after the failed one is admitted");
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0136")
    void anAdmittedBuildsTestPassesAWaitingAdmissionAndTheWaitingBuildFollows() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(30));
        CompletableFuture<HeapLedger.BuildReservation> second;
        try (HeapLedger.BuildReservation first = ledger.registerBuild("a", 512, 1792)) {
            second = async(() -> ledger.registerBuild("b", 512, 1792));
            waitUntil(() -> waited("b"), 10);
            try (HeapLedger.Reservation test = first.reserveTest(1280)) {
                assertEquals(1280, test.mib(), "the admitted build's Test does not queue behind the waiting admission");
                assertFalse(second.isDone());
            }
            assertFalse(second.isDone(), "the first build still holds its daemon");
        }
        try (HeapLedger.BuildReservation admitted = second.get(10, TimeUnit.SECONDS); HeapLedger.Reservation test = admitted.reserveTest(1280)) {
            assertEquals(1280, test.mib());
        }
        assertEquals(0, reservationFiles());
        assertEquals(0, ticketFiles());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0137")
    void aRequestWithAShortDeadlineBehindAWaitingHeadFailsAtItsDeadlineAndTheHeadKeepsWaiting() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(30));
        HeapLedger.BuildReservation holder = request(ledger, "holder", 1536);
        CompletableFuture<HeapLedger.BuildReservation> head = async(() -> request(ledger, "head", 1024));
        waitUntil(() -> waited("head"), 10);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> request(ledger(Duration.ofMillis(500)), "independent", 1).close());
        assertTrue(failure.getMessage().contains("independent daemon waited"), failure.getMessage());
        assertFalse(head.isDone());
        holder.close();
        head.get(10, TimeUnit.SECONDS).close();
        assertEquals(0, ticketFiles());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0138")
    void aReservationOfAHolderThatIsGoneIsNotCountedAndItsFilesAreDeleted() throws Exception {
        Path withLockFile = folder.resolve("gone-1.reservation");
        Path lockFile = folder.resolve("gone-1.reservation.lock");
        Path withoutLockFile = folder.resolve("gone-2.reservation");
        Files.writeString(withLockFile, "2000\tgone pid 1\tgroup-1\t2000");
        Files.writeString(lockFile, "");
        Files.writeString(withoutLockFile, "2000\tgone pid 2\tgroup-2\t2000");
        try (HeapLedger.BuildReservation reservation = request(ledger(Duration.ofSeconds(5)), "live", 2000)) {
            assertNotNull(reservation);
            assertEquals(1, reservationFiles(), "the live request is admitted although the gone holders' files name 4000 MiB");
            assertFalse(Files.exists(withLockFile) || Files.exists(lockFile) || Files.exists(withoutLockFile), "the leftovers of the gone holders are deleted");
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0139")
    void aReservationOfAnotherLiveProcessIsCountedUntilItEnds() throws Exception {
        External holder = new External(512, "old-build");
        waitUntil(() -> holder.saw("ADMITTED"), 60);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> request(ledger(Duration.ofMillis(300)), "new", 1600).close());
        assertTrue(failure.getMessage().contains("old-build daemon 512 MiB") && failure.getMessage().contains("new daemon waited") && failure.getMessage().contains("1600 MiB"),
                "who holds how much, and what was asked for: " + failure.getMessage());
        holder.release();
        assertTrue(holder.process.waitFor(30, TimeUnit.SECONDS), "the holder ends when its input ends");
        try (HeapLedger.BuildReservation build = ledger(Duration.ofSeconds(5)).registerBuild("new", 512, 1792);
                HeapLedger.Reservation test = build.reserveTest(1280)) {
            assertEquals(1280, test.mib());
        }
        assertEquals(0, reservationFiles());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0140")
    void closingDeletesTheReservationFiles() throws Exception {
        HeapLedger.BuildReservation reservation = request(ledger(Duration.ofSeconds(5)), "a", 100);
        assertEquals(1, reservationFiles());
        reservation.close();
        assertEquals(0, reservationFiles());
        assertEquals(0, lockFiles());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0141")
    void aTestThatCannotFitWithItsDaemonFailsWithoutWaiting() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(30));
        try (var build = ledger.registerBuild("build", 512, 2048)) {
            // The way, not the time: the request is refused by the check against the build's own maximum claim, before the wait loop that logs "waits for" and
            // ends with "waited ... minutes" is entered, although the wait allowed is 30 seconds.
            IllegalStateException refused = assertThrows(IllegalStateException.class, () -> build.reserveTest(1600));
            assertTrue(refused.getMessage().contains("exceeds the build's maximum claim"), refused.getMessage());
            assertFalse(refused.getMessage().contains("waited"), refused.getMessage());
            assertTrue(messages.stream().noneMatch(message -> message.contains("waits for")), messages.toString());
        }
        assertEquals(0, reservationFiles());
    }

    /**
     * Three builds whose daemons fit together (3 x 512 of 2048) and of which no two could then get their Test (1280): were they all admitted, each would hold its daemon and wait
     * for the others forever. The others are refused while the first has only its daemon, so the first gets its Test, and all three finish.
     */
    @Test
    @VeridgerCase("CF-TC-INT-0142")
    void aBuildIsNotAdmittedWhileItCouldKeepAnAdmittedOneFromFinishing() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(30));
        List<CompletableFuture<Long>> others = new ArrayList<>();
        try (HeapLedger.BuildReservation first = ledger.registerBuild("build-0", 512, 1792)) {
            for (String owner : List.of("build-1", "build-2")) {
                CompletableFuture<Long> other = async(() -> daemonAndTest(ledger, owner));
                awaitRefusal(owner, other);
                others.add(other);
            }
            try (HeapLedger.Reservation test = first.reserveTest(1280)) {
                assertEquals(1280, test.mib());
            }
        }
        for (CompletableFuture<Long> other : others) {
            assertEquals(1280, other.get(20, TimeUnit.SECONDS));
        }
        assertEquals(0, reservationFiles());
        assertEquals(0, ticketFiles());
    }

    private static long daemonAndTest(HeapLedger ledger, String owner) throws InterruptedException {
        try (HeapLedger.BuildReservation build = ledger.registerBuild(owner, 512, 1792); HeapLedger.Reservation test = build.reserveTest(1280)) {
            return test.mib();
        }
    }

    /** Each Test is within the claim (500, of which the daemon has 100) and the ledger has room for both; together they pass the claim the other builds were admitted by. */
    @Test
    @VeridgerCase("CF-TC-INT-0143")
    void theTestsOfABuildTogetherStayWithinItsClaim() throws Exception {
        HeapLedger ledger = ledger(Duration.ofSeconds(30));
        try (HeapLedger.BuildReservation build = ledger.registerBuild("build", 100, 500)) {
            HeapLedger.Reservation first = build.reserveTest(300);
            CompletableFuture<HeapLedger.Reservation> second = async(() -> build.reserveTest(300));
            waitUntil(() -> messages.stream().anyMatch(message -> message.startsWith("build test waits")) || second.isDone(), 10);
            assertFalse(second.isDone(), "1648 MiB are free, and the build has 100 left of its claim");
            first.close();
            second.get(10, TimeUnit.SECONDS).close();
        }
        assertEquals(0, reservationFiles());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0144")
    void separateClassLoadersCoordinateTheGlobalFileLock() throws Exception {
        var classes = HeapLedger.class.getProtectionDomain().getCodeSource().getLocation();
        try (var first = new URLClassLoader(new URL[] {classes}, ClassLoader.getPlatformClassLoader());
                var second = new URLClassLoader(new URL[] {classes}, ClassLoader.getPlatformClassLoader());
                var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (var loader : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    Object instance = newLedger(loader, Duration.ofSeconds(10));
                    Method register = instance.getClass().getMethod("registerBuild", String.class, long.class, long.class);
                    start.await();
                    for (int i = 0; i < 100; i++) {
                        try (var held = (AutoCloseable) register.invoke(instance, "classloader", 1L, 1L)) {
                            assertNotNull(held);
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        }
        assertEquals(0, reservationFiles());
        assertEquals(0, ticketFiles());
    }

    /**
     * One class loader of the JVM holds a reservation while another reads the same folder (a build script and an included build can load the ledger twice). On Linux, closing
     * any channel to a file the JVM holds a lock on releases that lock, so a ledger that opened the other loader's files to read them would let another process find them unlocked and
     * admit itself over the limit. Only Linux shows it: Windows keeps the lock. The other process asks after the read, so its first try tells.
     */
    @Test
    @VeridgerCase("CF-TC-INT-0145")
    void aReservationOfOneClassLoaderStaysHeldWhenAnotherReadsTheFolder() throws Exception {
        var classes = HeapLedger.class.getProtectionDomain().getCodeSource().getLocation();
        try (var first = new URLClassLoader(new URL[] {classes}, ClassLoader.getPlatformClassLoader());
                var second = new URLClassLoader(new URL[] {classes}, ClassLoader.getPlatformClassLoader())) {
            External other;
            try (AutoCloseable _ = registerBuild(newLedger(first, Duration.ofSeconds(30)), "held", 1536L)) {
                registerBuild(newLedger(second, Duration.ofSeconds(30)), "scanner", 100L).close();

                other = new External(1024, "other");
                waitUntil(() -> other.saw("WAITING") || other.saw("ADMITTED"), 60);
                assertFalse(other.saw("ADMITTED"), "another process was admitted while the reservation of the first class loader was still held: its lock was lost");
            }
            waitUntil(() -> other.saw("ADMITTED"), 60);
            other.release();
            assertTrue(other.process.waitFor(30, TimeUnit.SECONDS), "the other process ends when its input ends");
        }
        assertEquals(0, reservationFiles());
    }

    private static AutoCloseable registerBuild(Object ledger, String owner, long mib) throws ReflectiveOperationException {
        return (AutoCloseable) ledger.getClass().getMethod("registerBuild", String.class, long.class, long.class).invoke(ledger, owner, mib, mib);
    }

    /**
     * The {@code java} program of this JVM as the JDK reports it (every system reports it); {@code java.home} with {@code bin/java} only where it reports none.
     */
    private static Path javaProgram() {
        return ProcessHandle.current().info().command().map(Path::of).orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", "java"));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0146")
    void processesAreAdmittedInTheOrderTheyAskedAsTheOnesBeforeThemEnd() throws Exception {
        External first = new External(1536, "first");
        waitUntil(() -> first.saw("ADMITTED"), 60);
        External second = new External(1536, "second");
        waitUntil(() -> second.saw("WAITING"), 60);
        External third = new External(1536, "third");
        waitUntil(() -> third.saw("WAITING"), 60);
        assertFalse(second.saw("ADMITTED"), "the first holds 1536 of 2048");

        first.release();
        waitUntil(() -> second.saw("ADMITTED"), 60);
        assertFalse(third.saw("ADMITTED"), "the second asked before the third and holds 1536 now");
        second.release();
        waitUntil(() -> third.saw("ADMITTED"), 60);
        third.release();

        for (External process : List.of(first, second, third)) {
            assertTrue(process.process.waitFor(30, TimeUnit.SECONDS), "the process ends when its input ends");
            assertEquals(0, process.process.exitValue(), process.lines.toString());
        }
        assertEquals(0, reservationFiles());
        assertEquals(0, ticketFiles());
    }

    /** A request in a process of its own: says WAITING when it has to wait, ADMITTED when it holds its reservation, and releases it when its input ends. */
    public static final class Requester {
        static void main(String[] args) throws Exception {
            PrintStream answers = System.out;
            HeapLedger ledger = new HeapLedger(Path.of(args[0]), Long.parseLong(args[1]), Duration.ofSeconds(120), Duration.ofMillis(20), _ -> {
                answers.println("WAITING");
                answers.flush();
            });
            long mib = Long.parseLong(args[2]);
            try (HeapLedger.BuildReservation _ = ledger.registerBuild(args[3], mib, mib)) {
                answers.println("ADMITTED " + mib);
                answers.flush();
                System.in.transferTo(OutputStream.nullOutputStream());
            }
        }
    }

    /** The other process of a case, with what it printed so far. */
    private final class External {
        final Process process;
        final List<String> lines = new CopyOnWriteArrayList<>();

        External(long mib, String name) throws IOException {
            process = new ProcessBuilder(javaProgram().toString(), "-Xmx16m", "-cp", classpath(), Requester.class.getName(),
                    folder.toString(), Long.toString(LIMIT_MIB), Long.toString(mib), name).redirectErrorStream(true).start();
            children.add(process);
            Thread reader = new Thread(() -> {
                try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = in.readLine()) != null) {
                        lines.add(line.startsWith("ADMITTED") ? "ADMITTED" : line);
                        notifySignal();
                    }
                } catch (IOException e) {
                    lines.add("READ-FAILED " + e);
                    notifySignal();
                }
            });
            reader.setDaemon(true);
            reader.start();
        }

        boolean saw(String line) {
            return lines.contains(line);
        }

        /** Ends its input, so that it lets go and ends. */
        void release() throws IOException {
            process.getOutputStream().close();
        }

        void kill() throws InterruptedException {
            process.destroyForcibly();
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "the process did not end");
        }
    }

    /** A ledger of {@code loader}, made by reflection: the class the loader defines is not the class of this test. */
    private Object newLedger(ClassLoader loader, Duration wait) throws ReflectiveOperationException {
        Class<?> type = loader.loadClass(HeapLedger.class.getName());
        var constructor = type.getConstructor(Path.class, long.class, Duration.class, Duration.class, Consumer.class);
        return constructor.newInstance(folder, LIMIT_MIB, wait, Duration.ofMillis(5), (Consumer<String>) _ -> { });
    }

    private static String classpath() {
        try {
            return Path.of(HeapLedgerTest.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                    + File.pathSeparator + Path.of(HeapLedger.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private long count(String suffix) {
        try (var files = Files.list(folder)) {
            return files.filter(file -> file.getFileName().toString().endsWith(suffix)).count();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private long reservationFiles() {
        return count(".reservation");
    }

    private long ticketFiles() {
        return count(".waiting");
    }

    private long lockFiles() {
        return count(".lock") - 1; // ledger.lock is the global lock file, which stays
    }

    /** Waits on the test's signal monitor until {@code condition} holds or the deadline expires. */
    private void waitUntil(BooleanSupplier condition, int seconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        synchronized (signal) {
            while (!condition.getAsBoolean()) {
                long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    throw new AssertionError("the condition was not met in time");
                }
                long millis = TimeUnit.NANOSECONDS.toMillis(remainingNanos);
                int nanos = (int) (remainingNanos - TimeUnit.MILLISECONDS.toNanos(millis));
                signal.wait(millis, nanos);
            }
        }
    }
}
