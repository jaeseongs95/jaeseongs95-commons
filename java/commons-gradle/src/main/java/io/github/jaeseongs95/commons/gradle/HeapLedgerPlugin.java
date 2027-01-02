// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.File;
import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.services.BuildServiceRegistration;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.invocation.Gradle;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.tasks.Exec;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.api.tasks.testing.Test;
import org.gradle.build.event.BuildEventsListenerRegistry;
import org.jspecify.annotations.Nullable;

/**
 * The heap ledger ({@link HeapLedger}) of one project. Every project whose tasks start a JVM applies it (a module by {@link JavaConventionsPlugin}, the root project by applying it itself);
 * {@link HeapLedgerGuardPlugin} fails a build that runs such a task of a project without this plugin.
 *
 * <p>The ledger is off. A computer on which several builds run at once and must stay within one memory limit switches it on in its own
 * {@code ~/.gradle/gradle.properties} or on the command line, and states the limit: {@code <prefix>.heap.ledger=true}, {@code <prefix>.build.heapLimitMiB=<MiB>} (no default and no upper
 * bound). {@code <prefix>} is the Gradle property {@code commons.propertyPrefix} of the consuming build, by default {@code commons}.
 * With it on, a build reserves its daemon once. Every executing {@link Test}, {@link JavaExec} or {@link Exec} task reserves its heap (a {@code Test} also its child JVMs; an
 * {@code Exec} task gets {@code -Xmx} of the same size in {@code JAVA_TOOL_OPTIONS}). A task waits while the reservations of all builds that use the same ledger folder
 * ({@code <prefix>.heap.ledgerDir}, the Gradle user home's {@code <prefix>-heap-ledger} when not given) are over the limit, up to {@code <prefix>.heap.maxWaitMinutes} (60). A reservation counts the heap
 * that is stated: {@code -P<prefix>.test.heap} and {@code -P<prefix>.test.childHeap}, and {@code -P<prefix>.exec.heap} for a {@code JavaExec} task that states none and for every {@code Exec} task
 * ({@link HeapSizes}).
 *
 * <p>The tasks of the build that reserve heap (Test, JavaExec, Exec) run one at a time, and Gradle's scheduler is what holds them back. The ledger lets a build's own reservations
 * wait for each other only inside the task's first action, which is outside the scheduler: a task that waits there holds one of the {@code --max-workers} places. The task that holds
 * the reservation can be left without the place it needs to start its test JVM (a deadlock seen with a limit of 2048 MiB and {@code --max-workers=2}). The build's
 * maximum claim is its daemon and its largest task, so one task at a time is what the claim allows; the ledger's wait is left to the other processes. A build service with
 * {@code maxParallelUsages = 1} that every such task declares with {@code usesService} is the standard way: "Gradle will allow no more than the specified number of tasks to use the service
 * concurrently" (<a href="https://docs.gradle.org/current/userguide/build_services.html">Gradle build services</a>; it takes effect only for a task that declares the service with {@code usesService}).
 * The slot is a service of its own ({@link HeapSlot}): {@link HeapReservationService} is used by every task of the build (the first action of each creates it), and a limit on it would run all
 * tasks one at a time. A build's service lock belongs to that build, so an included build cannot take part in this slot: run the tests of an included build in the root build.
 */
public abstract class HeapLedgerPlugin implements Plugin<Project> {
    /** The id under which this plugin is registered. */
    static final String ID = "io.github.jaeseongs95.commons.heap-ledger";
    /** The extra property placed on every task configured by this plugin so {@link HeapLedgerGuardPlugin} can verify coverage. */
    static final String GUARDED_PROPERTY = "commons.heapLedger.guarded";

    private static final String RESERVATION_SERVICE = "heapReservation";
    private static final String CLAIM_PROPERTY = "commons.heapLedger.claim";

    /** What a task whose JVM starts further JVMs of its own reserves, read when the task graph is known and again when the task runs. */
    public interface HeapClaim extends Serializable {
        /**
         * The heap of the task's JVM and of every JVM it starts.
         *
         * @param task the task that claimed
         * @return the claim in MiB
         */
        long mib(Task task);
    }

    /**
     * States what a JavaExec task reserves in place of its own heap alone, as a plugin whose task forks further JVMs does. It may be stated before or after the ledger is applied; without the
     * ledger nothing reads it.
     *
     * @param task the task
     * @param claim its claim
     */
    public static void claim(JavaExec task, HeapClaim claim) {
        holder(task).claim = Objects.requireNonNull(claim, "claim");
    }

    /** The claim of one task, made by whoever asks first: the reserving action keeps the object, so a claim stated after the ledger was applied still reaches it. */
    private static final class ClaimHolder implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private @Nullable HeapClaim claim;
    }

    private static ClaimHolder holder(Task task) {
        var properties = task.getExtensions().getExtraProperties();
        if (!properties.has(CLAIM_PROPERTY)) {
            properties.set(CLAIM_PROPERTY, new ClaimHolder());
        }
        return (ClaimHolder) Objects.requireNonNull(properties.get(CLAIM_PROPERTY));
    }

    /** The slot that the tasks reserving heap share, so that Gradle's scheduler runs them one at a time ({@code maxParallelUsages = 1}). It holds nothing. */
    public abstract static class HeapSlot implements BuildService<BuildServiceParameters.None> {
        /** Creates the build service; instantiated by Gradle. */
        public HeapSlot() {
        }
    }

    /** Creates the plugin; instantiated by Gradle. */
    public HeapLedgerPlugin() {
    }

    /**
     * The registry that subscribes {@link HeapReservationService} to the completion of tasks (it releases a task's reservation); a plugin takes it by injection.
     *
     * @return injected build events listener registry
     */
    @Inject
    public abstract BuildEventsListenerRegistry getEventsListenerRegistry();

    @Override
    public void apply(Project project) {
        if (isOn(project)) {
            wire(project, HeapSizes.of(project.getProviders()));
        }
    }

    /** Whether this build uses the ledger. */
    static boolean isOn(Project project) {
        return isOn(project.getProviders());
    }

    /** Whether this build uses the ledger. */
    static boolean isOn(ProviderFactory providers) {
        ConsumerSettings settings = new ConsumerSettings(providers);
        String name = settings.name("heap.ledger");
        return settings.property("heap.ledger").map(value -> toBooleanStrict(name, value)).getOrElse(false);
    }

    /** Whether {@code task} has been configured by this plugin. */
    static boolean isGuarded(Task task) {
        return task.getExtensions().getExtraProperties().has(GUARDED_PROPERTY);
    }

    /** The sanitized owner name derived from the build's root directory. */
    static String ownerName(File rootDir) {
        String name = rootDir.getName();
        if (name.isEmpty()) {
            name = rootDir.toPath().toAbsolutePath().normalize().toString();
        }
        String sanitized = name.replace('\t', '_').replace('\r', '_').replace('\n', '_').trim();
        return sanitized.isEmpty() ? "build" : sanitized;
    }

    private void wire(Project project, HeapSizes sizes) {
        ProviderFactory providers = project.getProviders();
        Gradle gradle = project.getGradle();
        ConsumerSettings settings = new ConsumerSettings(providers);
        if (!settings.property("build.heapLimitMiB").isPresent()) {
            throw new GradleException("The heap ledger is on (" + settings.name("heap.ledger") + "=true) and its limit is not stated: give -P" + settings.name("build.heapLimitMiB") + "=<MiB>");
        }
        long limit = settings.wholeNumber("build.heapLimitMiB", 1, 0);
        // A build that waits for heap fails after an hour instead of holding its place for ever; -P<prefix>.heap.maxWaitMinutes changes it.
        long maxWaitMinutes = settings.wholeNumber("heap.maxWaitMinutes", 0, 60);
        // The first project registers the services and the later ones get the same ones.
        Provider<HeapReservationService> heapReservation = gradle.getSharedServices().registerIfAbsent(RESERVATION_SERVICE, HeapReservationService.class, spec -> {
            HeapReservationService.Parameters parameters = spec.getParameters();
            parameters.getLedgerFolder().set(settings.property("heap.ledgerDir").orElse(new File(gradle.getGradleUserHomeDir(), settings.prefix() + "-heap-ledger").getPath()));
            parameters.getLimitMiB().set(limit);
            parameters.getMaxWaitMinutes().set(maxWaitMinutes);
            parameters.getOwner().set(ownerName(project.getRootDir()));
        });
        getEventsListenerRegistry().onTaskCompletion(heapReservation);
        Provider<HeapSlot> heapSlot = gradle.getSharedServices().registerIfAbsent("heapSlot", HeapSlot.class, spec -> spec.getMaxParallelUsages().set(1));

        // The build's maximum claim is its daemon and its largest task. Each project states the largest of its own tasks that the build runs, when the graph is known; the service takes the
        // largest of those. A project reads no task of another (https://docs.gradle.org/current/userguide/isolated_projects.html), and the parameters of a build service are what the
        // configuration cache keeps of it (https://docs.gradle.org/current/userguide/build_services.html).
        List<Task> jvmTasks = new ArrayList<>();
        project.getTasks().configureEach(task -> {
            if (startsJvm(task)) {
                jvmTasks.add(task);
            }
        });
        String path = project.getPath();
        gradle.getTaskGraph().whenReady(graph -> {
            long largest = jvmTasks.stream().filter(graph::hasTask).mapToLong(task -> claimMiB(task, sizes)).max().orElse(0L);
            // Under Isolated Projects only findByName may read the registrations (https://docs.gradle.org/current/userguide/isolated_projects.html); the service was registered above.
            BuildServiceRegistration<?, ?> registration = Objects.requireNonNull(gradle.getSharedServices().getRegistrations().findByName(RESERVATION_SERVICE), RESERVATION_SERVICE);
            ((HeapReservationService.Parameters) registration.getParameters()).getClaims().put(path, largest);
        });

        // usesService only declares the service; Gradle creates it when something asks for it, so the first action of every task asks (the later asks return the same instance).
        // The actions are classes that hold only providers: an action cannot hold the project or the plugin, which the configuration cache cannot store.
        TaskContainer tasks = project.getTasks();
        tasks.configureEach(task -> {
            task.getExtensions().getExtraProperties().set(GUARDED_PROPERTY, Boolean.TRUE);
            task.usesService(heapReservation);
            task.doFirst("reserveHeap", new CreateReservationService(heapReservation));
        });
        tasks.withType(Test.class).configureEach(test -> {
            test.usesService(heapSlot);
            test.doFirst("reserveTestHeap", new ReserveTestHeap(heapReservation, sizes.test(), sizes.child(), sizes.childrenFloorMiB()));
        });
        // A JavaExec task starts a JVM too (the tools of a repository's own module): it gets a stated heap when it has none, and reserves it before it starts.
        tasks.withType(JavaExec.class).configureEach(exec -> {
            exec.usesService(heapSlot);
            if (exec.getMaxHeapSize() == null) {
                exec.setMaxHeapSize(sizes.exec().get());
            }
            exec.doFirst("reserveExecHeap", new ReserveJavaExecHeap(heapReservation, sizes.exec(), holder(exec)));
        });
        // An Exec task can start a JVM too (one that runs java): it reserves -P<prefix>.exec.heap (512m) before it starts, and the JVM gets -Xmx of the
        // same size. The option is added to JAVA_TOOL_OPTIONS, which every one of them reads
        // (https://docs.oracle.com/en/java/javase/25/troubleshoot/environment-variables-and-system-properties.html), when the task runs, after the options the task itself put there.
        tasks.withType(Exec.class).configureEach(exec -> {
            exec.usesService(heapSlot);
            exec.doFirst("reserveExecHeap", new ReserveExecHeap(heapReservation, sizes.exec()));
        });
    }

    /** Whether the task starts a JVM, and so reserves heap. */
    static boolean startsJvm(Task task) {
        return task instanceof Test || task instanceof JavaExec || task instanceof Exec;
    }

    /** What a task reserves, in MiB: 0 for one that starts no JVM. */
    static long claimMiB(Task task, HeapSizes sizes) {
        HeapClaim claim = task instanceof JavaExec ? holder(task).claim : null;
        if (claim != null) {
            return claim.mib(task);
        }
        return switch (task) {
            case Test test -> testClaimMiB(test, sizes.test().get(), sizes.child().get(), sizes.childrenFloorMiB());
            case JavaExec exec -> HeapBudget.parseMiB(exec.getMaxHeapSize() != null ? exec.getMaxHeapSize() : sizes.exec().get());
            case Exec _ -> HeapBudget.parseMiB(sizes.exec().get());
            default -> 0L;
        };
    }

    /** What a Test task reserves: every fork's heap and the heap of the JVMs its tests start. */
    private static long testClaimMiB(Test test, String testHeap, String childHeap, long childrenFloorMiB) {
        long heap = HeapBudget.parseMiB(test.getMaxHeapSize() != null ? test.getMaxHeapSize() : testHeap);
        long children = Math.max(Math.multiplyExact(2L, HeapBudget.parseMiB(childHeap)), childrenFloorMiB);
        return Math.multiplyExact(test.getMaxParallelForks(), Math.addExact(heap, children));
    }

    private static void reserve(Provider<HeapReservationService> reservation, String path, long mib) {
        try {
            reservation.get().reserveTest(path, mib);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GradleException("Interrupted while " + path + " waited for its heap reservation", e);
        }
    }

    /** Kotlin's {@code String.toBooleanStrict()}: only {@code true} and {@code false}, in lower case. */
    private static boolean toBooleanStrict(String name, String value) {
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(name + " must be true or false, not '" + value + "'");
        };
    }

    // The task actions are records of providers, not lambdas: the configuration cache stores an action by its components.

    private record CreateReservationService(Provider<HeapReservationService> reservation) implements Action<Task> {
        @Override
        public void execute(Task task) {
            try {
                reservation.get().register();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GradleException("Interrupted while registering heap reservation for " + task.getPath(), e);
            }
        }
    }

    private record ReserveTestHeap(Provider<HeapReservationService> reservation, Provider<String> testHeap, Provider<String> childHeap, long childrenFloorMiB) implements Action<Task> {
        @Override
        public void execute(Task task) {
            Test test = (Test) task;
            reserve(reservation, test.getPath(), testClaimMiB(test, testHeap.get(), childHeap.get(), childrenFloorMiB));
        }
    }

    private record ReserveJavaExecHeap(Provider<HeapReservationService> reservation, Provider<String> execHeap, ClaimHolder stated) implements Action<Task> {
        @Override
        public void execute(Task task) {
            JavaExec exec = (JavaExec) task;
            HeapClaim claim = stated.claim;
            reserve(reservation, exec.getPath(), claim != null ? claim.mib(exec) : HeapBudget.parseMiB(exec.getMaxHeapSize() != null ? exec.getMaxHeapSize() : execHeap.get()));
        }
    }

    private record ReserveExecHeap(Provider<HeapReservationService> reservation, Provider<String> execHeap) implements Action<Task> {
        @Override
        public void execute(Task task) {
            Exec exec = (Exec) task;
            String heap = execHeap.get();
            reserve(reservation, exec.getPath(), HeapBudget.parseMiB(heap));
            Object stated = exec.getEnvironment().get("JAVA_TOOL_OPTIONS");
            String options = Stream.of(stated == null ? "" : stated.toString(), "-Xmx" + heap).filter(option -> !option.isBlank()).collect(Collectors.joining(" "));
            exec.environment("JAVA_TOOL_OPTIONS", options);
        }
    }
}
