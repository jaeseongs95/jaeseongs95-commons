// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.aot;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.sun.management.OperatingSystemMXBean;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.files.FolderRemoval;
import io.github.jaeseongs95.commons.files.GrowingFiles;
import io.github.jaeseongs95.commons.install.RenderedFile;
import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.process.ToolRunner;
import io.github.jaeseongs95.commons.securefiles.HeldFolder;
import io.github.jaeseongs95.commons.securefiles.NewFile;
import io.github.jaeseongs95.commons.securefiles.OwnedPath;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;

/**
 * How the programs of an installation start: {@code java @<lib>/run/<id>.args}. That argument file has a fixed path and names either the installed JAR, or the extracted copy
 * of it with the AOT cache that a training run on this computer made
 * (<a href="https://docs.spring.io/spring-boot/reference/packaging/aot-cache.html">Spring Boot: AOT Cache</a>). A JVM that cannot use a cache starts without it.
 *
 * <p>Whoever replaces an installed JAR first points the argument files back at the installed JARs ({@link #reset}), so that an interruption at any moment leaves a file that
 * starts what is installed. The caches are built ({@link #build}) once the new programs run, so that nobody waits for them, and are used from the next start on. Each build has
 * a folder of its own, so the argument file of before stays usable until {@link #removeUnused}.
 */
public final class AotStart {

    private static final Pattern BUILD_FOLDER = Pattern.compile("[0-9a-f]{64}-[0-9a-f]{8}(-earlier)?");
    private static final String CACHE = "app.aot";

    /**
     * The Java that extracts and runs the programs.
     *
     * @param java the launcher
     * @param extractOptions the options of the JVM that extracts a JAR
     * @param environment what the environment of every JVM that is started is made of; a caller removes the variables that put options or classes into a JVM
     */
    public record Jvm(String java, List<String> extractOptions, ToolProcess.Environment environment) {
        /**
         * Copies the options.
         *
         * @throws NullPointerException when a part is {@code null}
         */
        public Jvm {
            Objects.requireNonNull(java, "java");
            extractOptions = List.copyOf(extractOptions);
            Objects.requireNonNull(environment, "environment");
        }
    }

    /**
     * One program that starts through an argument file.
     *
     * @param id the name of its argument file and of the folder of its builds
     * @param jarFileName the name of its JAR in the folder of the programs
     * @param jvmOptions the options that the program starts with, which a cache has to be made and tried with
     * @param trainingJvmOptions further options of the JVM of a training start
     * @param trainingArguments the arguments of the program in a training start
     */
    public record Program(String id, String jarFileName, List<String> jvmOptions, List<String> trainingJvmOptions, List<String> trainingArguments) {
        /**
         * Checks the names and copies the lists.
         *
         * @throws IllegalArgumentException when a name is no plain file name: blank, {@code .} or {@code ..}, or with a separator, a quotation mark or a control character
         */
        public Program {
            requireName(id);
            requireName(jarFileName);
            jvmOptions = List.copyOf(jvmOptions);
            trainingJvmOptions = List.copyOf(trainingJvmOptions);
            trainingArguments = List.copyOf(trainingArguments);
        }
    }

    /**
     * The account that services run as, and how a program is run as it.
     *
     * @param name the name of the account, as the file system knows it
     * @param runAs the command that runs a program as the account, to be put before it
     */
    public record ServiceAccount(String name, List<String> runAs) {
        /**
         * Checks and copies.
         *
         * @throws IllegalArgumentException when the name is blank or the command empty
         */
        public ServiceAccount {
            runAs = List.copyOf(runAs);
            if (name.isBlank() || runAs.isEmpty()) {
                throw new IllegalArgumentException("An account needs a name and a command that runs a program as it");
            }
        }
    }

    /** Why a training start by the caller is not made. */
    @FunctionalInterface
    public interface Refusal {
        /**
         * Judges what the training start would read, such as with {@link TrainingInputs#refusal}.
         *
         * @return why no training is made, or empty when it is
         * @throws IOException when it cannot be judged
         */
        Optional<String> get() throws IOException;
    }

    /** Who trains a program. */
    public sealed interface Training {

        /**
         * The training runs with the rights of the caller.
         *
         * @param refusal asked before a training start, not where the cache of an earlier build is taken again
         */
        record AsCaller(Refusal refusal) implements Training {
            /**
             * Checks the part.
             *
             * @throws NullPointerException when {@code refusal} is {@code null}
             */
            public AsCaller {
                Objects.requireNonNull(refusal, "refusal");
            }
        }

        /**
         * The program is trained, and its cache tried, by a JVM of its own account, which reads the settings exactly as the service does and can do no more than the service.
         * Such a cache is for that account only.
         *
         * @param account the account
         */
        record AsAccount(ServiceAccount account) implements Training {
            /**
             * Checks the part.
             *
             * @throws NullPointerException when {@code account} is {@code null}
             */
            public AsAccount {
                Objects.requireNonNull(account, "account");
            }
        }

        /**
         * No cache is made or tried.
         *
         * @param why what the computer lacks
         */
        record Unavailable(String why) implements Training {
            /**
             * Checks the part.
             *
             * @throws NullPointerException when {@code why} is {@code null}
             */
            public Unavailable {
                Objects.requireNonNull(why, "why");
            }
        }
    }

    /**
     * The bounds of the builds.
     *
     * @param training how long one JVM of a build may run; a cache is an optimisation, so the program then starts without it
     * @param grace the time a JVM that is ended has to end by itself
     * @param endWait how long the end of a killed JVM is waited for
     * @param maxCacheBytes the largest cache that is taken over from the account of a service, which makes the file that is copied
     * @param memoryToBuildAtOnce the memory of the computer from which on the programs are built side by side
     */
    public record Limits(Duration training, Duration grace, Duration endWait, long maxCacheBytes, long memoryToBuildAtOnce) {
        /**
         * Checks the values.
         *
         * @throws IllegalArgumentException when {@code training} or {@code endWait} is not positive, or another value is negative
         */
        public Limits {
            if (training.isNegative() || training.isZero() || grace.isNegative() || endWait.isNegative() || endWait.isZero()) {
                throw new IllegalArgumentException("The times of a build are positive, and the grace is not negative");
            }
            if (maxCacheBytes < 0 || memoryToBuildAtOnce < 0) {
                throw new IllegalArgumentException("The sizes of a build are not negative");
            }
        }
    }

    /**
     * A program that got no cache.
     *
     * @param program its id
     * @param refusal the path that was refused and why, or what else the computer lacks; null after a training start that did not succeed
     */
    public record Uncached(String program, @Nullable String refusal) {
    }

    /** The folder of a build, or why there is none: a refusal, or null where the build or its training start failed. */
    private record Built(@Nullable Path folder, @Nullable String refusal) {

        private static final Built FAILED = new Built(null, null);

        private static Built of(Path folder) {
            return new Built(folder, null);
        }

        private static Built refused(String refusal) {
            return new Built(null, refusal);
        }
    }

    private final ToolRunner runner;
    private final Path lib;
    private final Jvm jvm;
    private final String header;
    private final List<Program> programs;
    private final Function<Program, Training> training;
    private final Limits limits;

    /**
     * The AOT start of one installation.
     *
     * @param runner runs the JVMs
     * @param lib the folder of the installed JARs; the argument files and the builds are in its folder {@code run}
     * @param jvm the Java of the installation
     * @param header the comment that the first line of every argument file holds, without the {@code #}
     * @param programs the programs, each with an id of its own
     * @param training who trains a program, asked once for each program that is built
     * @param limits the bounds of the builds
     * @throws IllegalArgumentException when there is no program, two have one id, the header is more than one line, or the folder holds a quotation mark or a control character
     */
    public AotStart(ToolRunner runner, Path lib, Jvm jvm, String header, List<Program> programs, Function<Program, Training> training, Limits limits) {
        this.runner = Objects.requireNonNull(runner, "runner");
        this.lib = Objects.requireNonNull(lib, "lib");
        this.jvm = Objects.requireNonNull(jvm, "jvm");
        this.header = Objects.requireNonNull(header, "header");
        this.programs = List.copyOf(programs);
        this.training = Objects.requireNonNull(training, "training");
        this.limits = Objects.requireNonNull(limits, "limits");
        Set<String> ids = new HashSet<>();
        if (this.programs.isEmpty() || !this.programs.stream().allMatch(program -> ids.add(program.id()))) {
            throw new IllegalArgumentException("There is no program, or two have one id");
        }
        if (header.indexOf('\n') >= 0 || header.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("The header is one line");
        }
        if (lib.toString().chars().anyMatch(c -> c == '"' || Character.isISOControl(c))) {
            throw new IllegalArgumentException("The folder of the programs holds a character that an argument file cannot");
        }
    }

    /**
     * The argument files as they are before a cache is made: each names the installed JAR.
     *
     * @return one file for each program
     */
    public List<RenderedFile> argumentFiles() {
        String folder = slashed(lib);
        return programs.stream()
                .map(program -> new RenderedFile(folder + "/run/" + program.id() + ".args", arguments(null, folder + "/" + program.jarFileName()), encoding()))
                .toList();
    }

    /**
     * Points every argument file that there is at the installed JAR.
     *
     * @return what each of them said, for {@link #restore}
     * @throws IOException when a file cannot be read or written
     */
    public Map<Path, byte[]> reset() throws IOException {
        Map<Path, byte[]> previous = new LinkedHashMap<>();
        for (Program program : programs) {
            Path file = argumentsFile(program);
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                previous.put(file, Files.readAllBytes(file));
                write(file, arguments(null, slashed(lib.resolve(program.jarFileName()))).getBytes(encoding()));
            }
        }
        return previous;
    }

    /**
     * Puts back what {@link #reset} returned, when the JARs of that time are installed again.
     *
     * @param previous the files and their bytes
     * @throws IOException when a file cannot be written
     */
    public void restore(Map<Path, byte[]> previous) throws IOException {
        for (Map.Entry<Path, byte[]> file : previous.entrySet()) {
            write(file.getKey(), file.getValue());
        }
    }

    /**
     * Extracts each installed program that has an argument file, gives it an AOT cache and switches the argument file to them. The cache of an earlier build of the same JAR
     * stays in use while the JVM accepts it with these options; otherwise a training run makes one. Only a training start that succeeded, which shows that the extracted
     * program starts, makes a cache; a program without one keeps starting from its installed JAR. The programs may run meanwhile, so a training start must end before the
     * program takes a port or writes, which the options and arguments of the program see to.
     *
     * @return the programs that got no cache
     * @throws InterruptedException when the thread is interrupted
     */
    public List<Uncached> build() throws InterruptedException {
        List<Program> installed = programs.stream().filter(program -> Files.isRegularFile(argumentsFile(program), LinkOption.NOFOLLOW_LINKS)).toList();
        List<Callable<Built>> builds = installed.stream()
                .<Callable<Built>>map(program -> () -> {
                    try {
                        return build(program);
                    } catch (FileSystemException refused) {
                        return Built.refused(TrainingInputs.describe(refused));
                    } catch (IOException failure) {
                        System.getLogger(AotStart.class.getName()).log(System.Logger.Level.DEBUG, "No cache for {0} ({1})", program.id(),
                                failure.getClass().getSimpleName());
                        return Built.FAILED;
                    }
                })
                .toList();
        List<Future<Built>> built;
        long memory = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class).getTotalMemorySize();
        try (ExecutorService workers = Executors.newFixedThreadPool(
                buildsAtOnce(Runtime.getRuntime().availableProcessors(), memory, limits.memoryToBuildAtOnce(), programs.size()))) {
            built = workers.invokeAll(builds);
        }

        List<Uncached> incomplete = new ArrayList<>();
        for (int index = 0; index < installed.size(); index++) {
            Program program = installed.get(index);
            Built result = result(built.get(index));
            Path folder = result.folder();
            if (folder == null || !use(program, folder)) {
                incomplete.add(new Uncached(program.id(), result.refusal()));
            }
        }
        return incomplete;
    }

    /**
     * What to tell about the programs that got no cache: a run that was refused something ends the same way when it is run again, so only after a failed training start is
     * another run advised.
     *
     * @param uncached what {@link #build} returned
     * @return the text, empty for no program
     */
    public static String explain(List<Uncached> uncached) {
        Map<Optional<String>, List<String>> reasons = new LinkedHashMap<>();
        uncached.forEach(each -> reasons.computeIfAbsent(Optional.ofNullable(each.refusal()), _ -> new ArrayList<>()).add(each.program()));
        return reasons.entrySet().stream()
                .map(entry -> "No AOT cache for " + String.join(", ", entry.getValue()) + ": " + entry.getKey()
                        .map(refusal -> refusal + ". Running the installer again changes nothing until this is put right.")
                        .orElse("the training start did not succeed. Run the installer of this release again to retry."))
                .collect(Collectors.joining(" "));
    }

    /**
     * Removes the folders of the builds that no argument file names, and nothing else.
     *
     * @throws IOException when a folder cannot be listed or removed
     */
    public void removeUnused() throws IOException {
        for (Program program : programs) {
            Path programFolder = lib.resolve("run").resolve(program.id());
            Path file = argumentsFile(program);
            if (!Files.isDirectory(programFolder, LinkOption.NOFOLLOW_LINKS) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            // the names that are looked for are ASCII, which a one-byte decoding finds in a file of any encoding
            String used = Files.readString(file, StandardCharsets.ISO_8859_1);
            try (DirectoryStream<Path> builds = Files.newDirectoryStream(programFolder)) {
                for (Path build : builds) {
                    String name = String.valueOf(build.getFileName());
                    if (BUILD_FOLDER.matcher(name).matches() && !used.contains("/" + name + "/")) {
                        FolderRemoval.remove(build);
                    }
                }
            }
        }
    }

    /**
     * The programs are built side by side where that is faster: on one processor the training runs only take turns, and a computer with little memory keeps room for the
     * services that run meanwhile.
     */
    static int buildsAtOnce(int processors, long totalMemory, long memoryToBuildAtOnce, int programs) {
        return processors > 1 && totalMemory >= memoryToBuildAtOnce ? programs : 1;
    }

    private static Built result(Future<Built> built) throws InterruptedException {
        try {
            return built.get();
        } catch (ExecutionException failure) {
            throw new IllegalStateException("the cache of a program could not be made", failure.getCause());
        }
    }

    /** Lets the services read the build and points the argument file of the program at it. */
    private boolean use(Program program, Path folder) {
        try {
            readableByTheServices(lib.resolve("run"));
            write(argumentsFile(program), arguments(slashed(folder.resolve(CACHE)), slashed(folder.resolve(program.jarFileName()))).getBytes(encoding()));
            return true;
        } catch (IOException failure) {
            System.getLogger(AotStart.class.getName()).log(System.Logger.Level.DEBUG, "The build of {0} is not used ({1})", program.id(),
                    failure.getClass().getSimpleName());
            return false;
        }
    }

    /** The folder of the build that the program is to start from, or why no cache could be made. */
    private Built build(Program program) throws IOException, InterruptedException {
        Training how = training.apply(program);
        if (how instanceof Training.Unavailable(String why)) {
            return Built.refused(why);
        }
        ServiceAccount account = how instanceof Training.AsAccount(ServiceAccount named) ? named : null;
        // the command that a JVM which takes the cache of this program starts with: none for the caller itself
        List<String> as = account == null ? List.of() : account.runAs();
        Path jar = lib.resolve(program.jarFileName());
        Path programFolder = lib.resolve("run").resolve(program.id());
        Files.createDirectories(programFolder);
        String digest = Digests.stream(out -> Files.copy(jar, out));
        Path folder = programFolder.resolve(digest + "-" + UUID.randomUUID().toString().substring(0, 8));

        List<String> extract = new ArrayList<>(List.of(jvm.java()));
        extract.addAll(jvm.extractOptions());
        extract.addAll(List.of("-Djarmode=tools", "-jar", slashed(jar), "extract", "--destination", slashed(folder)));
        if (!run(extract, programFolder)) {
            FolderRemoval.remove(folder);
            return Built.FAILED;
        }

        Path earlier = earlierBuild(programFolder, digest, folder).orElse(null);
        if (earlier != null && putInPlaceOf(earlier, folder)) {
            folder = earlier;
            if (account != null) {
                readableByTheServices(lib.resolve("run"), folder);
            }
            if (accepts(program, folder, as)) {
                return Built.of(folder);
            }
            Files.delete(folder.resolve(CACHE));
        }

        if (account != null) {
            readableByTheServices(lib.resolve("run"), folder);
            if (trainAs(program, folder, account)) {
                return Built.of(folder);
            }
            FolderRemoval.remove(folder);
            return Built.FAILED;
        }
        if (how instanceof Training.AsCaller(Refusal refusal)) {
            Optional<String> refused = refusal.get();
            if (refused.isPresent()) {
                FolderRemoval.remove(folder);
                return Built.refused(refused.orElseThrow());
            }
        }
        Path cache = folder.resolve(CACHE);
        // what the training run leaves behind as temporary files goes with this folder
        Path temporary = Files.createDirectories(folder.resolve("tmp"));
        boolean succeeded = run(trainingCommand(List.of(), program, folder, cache, temporary), folder);
        FolderRemoval.remove(temporary);

        if (!succeeded || !Files.isRegularFile(cache, LinkOption.NOFOLLOW_LINKS)) {
            FolderRemoval.remove(folder);
            return Built.FAILED;
        }
        return Built.of(folder);
    }

    private List<String> trainingCommand(List<String> as, Program program, Path folder, Path cache, Path temporary) {
        List<String> train = new ArrayList<>(as);
        train.add(jvm.java());
        train.addAll(program.jvmOptions());
        train.add("-XX:AOTCacheOutput=" + slashed(cache));
        train.add("-Djava.io.tmpdir=" + slashed(temporary));
        train.addAll(program.trainingJvmOptions());
        train.addAll(List.of("-jar", slashed(folder.resolve(program.jarFileName()))));
        train.addAll(program.trainingArguments());
        return train;
    }

    /**
     * The training run of a program by the account of its service. The JVM writes into a folder of that account in the folder of the build, which only the caller can change.
     * The caller takes that folder back before it looks into it, and copies the cache into a new file of its own, from a plain file that the account made. The account's
     * services may run all the while, so nothing in the folder is looked at before they can no longer reach it.
     */
    private boolean trainAs(Program program, Path folder, ServiceAccount account) throws IOException, InterruptedException {
        Path output = Files.createTempDirectory(folder, "tmp");
        // open before the account has it: a folder that the account closed cannot be opened any more
        try (HeldFolder held = HeldFolder.open(output)) {
            UserPrincipal caller = Files.getOwner(output);
            UserPrincipal owner = output.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(account.name());
            own(output, owner);
            Path made = output.resolve(CACHE);
            boolean succeeded;
            try {
                succeeded = run(trainingCommand(account.runAs(), program, folder, made, output), folder);
            } finally {
                // the owner comes first: an account that still owns the folder could change the mode again
                own(output, caller);
                held.makePrivate();
            }
            if (!succeeded || !Files.isRegularFile(made, LinkOption.NOFOLLOW_LINKS)
                    || !Objects.equals(Files.getOwner(made, LinkOption.NOFOLLOW_LINKS), owner)) {
                return false;
            }
            try (SeekableByteChannel cache = Files.newByteChannel(made, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                return GrowingFiles.keepWhole(cache, folder.resolve(CACHE), limits.maxCacheBytes());
            }
        } finally {
            FolderRemoval.remove(output);
        }
    }

    /** Gives {@code path} itself this owner, never what a link points to. */
    private static void own(Path path, UserPrincipal owner) throws IOException {
        Objects.requireNonNull(Files.getFileAttributeView(path, FileOwnerAttributeView.class, LinkOption.NOFOLLOW_LINKS), "a file system without owners")
                .setOwner(owner);
    }

    /** An earlier build of the same JAR with a cache that no other account than this one or an administrator can change. */
    private static Optional<Path> earlierBuild(Path programFolder, String digest, Path fresh) throws IOException {
        try (DirectoryStream<Path> folders = Files.newDirectoryStream(programFolder)) {
            for (Path folder : folders) {
                String name = String.valueOf(folder.getFileName());
                Path cache = folder.resolve(CACHE);
                if (!Objects.equals(folder, fresh) && name.startsWith(digest + "-") && BUILD_FOLDER.matcher(name).matches()
                        && Files.isRegularFile(cache, LinkOption.NOFOLLOW_LINKS) && onlyOursToChange(folder) && onlyOursToChange(cache)) {
                    return Optional.of(folder);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Puts the fresh extraction where an earlier build is and gives it that build's cache. A cache holds the paths of the files it was made with, so it serves only there;
     * everything but its bytes is new, with what the folder of the program gives today, such as the access of the accounts that the services have now. Not where the earlier
     * build cannot be moved, as while a program runs from it.
     */
    private static boolean putInPlaceOf(Path earlier, Path fresh) throws IOException {
        Path aside = fresh.resolveSibling(fresh.getFileName() + "-earlier");
        try {
            Files.move(earlier, aside, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException inUse) {
            System.getLogger(AotStart.class.getName()).log(System.Logger.Level.DEBUG, "An earlier build is in use ({0})", inUse.getClass().getSimpleName());
            return false;
        }
        Files.move(fresh, earlier, StandardCopyOption.ATOMIC_MOVE);
        // into a file that is made new; one that was cut short is refused when the JVM is asked
        try (InputStream bytes = Files.newInputStream(aside.resolve(CACHE), LinkOption.NOFOLLOW_LINKS)) {
            Files.copy(bytes, earlier.resolve(CACHE));
        }
        FolderRemoval.remove(aside);
        return true;
    }

    /** Whether the JVM takes the cache of the build: with {@code -XX:AOTMode=on} it does not start without it. */
    private boolean accepts(Program program, Path folder, List<String> as) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(as);
        command.add(jvm.java());
        command.addAll(program.jvmOptions());
        command.addAll(List.of("-XX:AOTCache=" + slashed(folder.resolve(CACHE)), "-XX:AOTMode=on", "-cp", slashed(folder.resolve(program.jarFileName())), "-version"));
        return run(command, folder);
    }

    private static boolean onlyOursToChange(Path path) throws IOException {
        try {
            OwnedPath.require(path);
            return true;
        } catch (FileSystemException refused) {
            System.getLogger(AotStart.class.getName()).log(System.Logger.Level.DEBUG, "An earlier build is left aside: {0}", TrainingInputs.describe(refused));
            return false;
        }
    }

    /** Whether the command ended by itself with the exit status zero. */
    private boolean run(List<String> command, Path folder) throws IOException, InterruptedException {
        return runner.run(ToolProcess.Command.of(command, limits.training(), limits.grace(), limits.endWait())
                .inDirectory(folder)
                .withEnvironment(jvm.environment())).exitCode().equals(OptionalInt.of(0));
    }

    /** The caller may run with a umask that would keep the services out; with ACLs the folders give what their parent gives. */
    private static void readableByTheServices(Path folder) throws IOException {
        for (Path path : TrainingInputs.tree(folder)) {
            FileModes.apply(path, Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) ? FileModes.WORLD_EXECUTABLE : FileModes.WORLD_READABLE);
        }
    }

    /** One build and the folders above it; the other programs are built meanwhile, so their folders are not walked. */
    private static void readableByTheServices(Path run, Path build) throws IOException {
        FileModes.apply(run, FileModes.WORLD_EXECUTABLE);
        FileModes.apply(run.resolve(String.valueOf(build.getParent().getFileName())), FileModes.WORLD_EXECUTABLE);
        readableByTheServices(build);
    }

    private Path argumentsFile(Program program) {
        return lib.resolve("run").resolve(program.id() + ".args");
    }

    private String arguments(@Nullable String cache, String jar) {
        StringBuilder text = new StringBuilder("# ").append(header).append('\n');
        if (cache != null) {
            // a cache that the JVM refuses is reported in the log, never on the standard output of the program
            text.append("\"-XX:AOTCache=").append(cache).append("\"\n-Xlog:disable\n-Xlog:all=warning:stderr\n");
        }
        return text.append("-jar\n\"").append(jar).append("\"\n").toString();
    }

    /** The java launcher reads an argument file in the encoding of the host, which on Windows is its ANSI code page. */
    private static Charset encoding() {
        return Charset.forName(System.getProperty("native.encoding"));
    }

    private static void write(Path file, byte[] content) throws IOException {
        Path folder = Objects.requireNonNull(file.toAbsolutePath().getParent(), "the folder of the file");
        try (PinnedDirectory pinned = PinnedDirectory.open(folder.toRealPath())) {
            pinned.writeAtomic(String.valueOf(file.getFileName()), NewFile.of(PinnedDirectory.NewFileMode.WORLD_READABLE).over(AtomicFiles.Existing.ANY_FILE),
                    out -> out.write(content));
        }
    }

    private static void requireName(String name) {
        if (name.isBlank() || ".".equals(name) || "..".equals(name)
                || name.chars().anyMatch(c -> c == '/' || c == '\\' || c == '"' || Character.isISOControl(c))) {
            throw new IllegalArgumentException("Not a plain file name: " + name);
        }
    }

    private static String slashed(Path path) {
        return path.toString().replace('\\', '/');
    }
}
