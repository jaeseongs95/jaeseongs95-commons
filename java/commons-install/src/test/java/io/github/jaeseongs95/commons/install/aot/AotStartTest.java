// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.aot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.install.RenderedFile;
import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.process.ToolRunner;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.securefiles.PrivateFolder;
import io.github.jaeseongs95.commons.securefiles.WellKnownAccount;
import io.github.jaeseongs95.commons.securefiles.WellKnownAccounts;
import io.github.jaeseongs95.commons.test.AccessDenials;
import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The argument files through which the programs start: what they name before, during and after a build of the caches. */
@VeridgerKind("UNIT")
class AotStartTest {

    private static final String HEADER = "Rendered by the installer. Do not edit: the next run replaces this file.";
    private static final List<String> SERVICE_OPTIONS = List.of("-Duser.timezone=UTC", "-XX:+ExitOnOutOfMemoryError");
    private static final List<String> TOOL_OPTIONS = List.of("-Duser.timezone=UTC");
    private static final String ON_REFRESH = "-Dspring.context.exit=onRefresh";
    private static final AotStart.Limits LIMITS = new AotStart.Limits(Duration.ofMinutes(1), Duration.ofSeconds(1), Duration.ofSeconds(1), 1024, 0);

    private static final AotStart.Program MCP = service("mcp");
    private static final AotStart.Program ADMIN = service("admin");
    private static final AotStart.Program TOOL = new AotStart.Program("tool", "app-tool.jar", TOOL_OPTIONS, List.of(), List.of("--help"));
    private static final List<AotStart.Program> PROGRAMS = List.of(MCP, ADMIN, TOOL);

    @TempDir
    Path root;

    private Path lib;
    private Path etc;
    private Path driver;
    /** What the training start of the stand-in does: it succeeds, fails with a cache, or fails without one. */
    private int trainingExit;
    private boolean cacheMade = true;
    /** Whether the JVM of the stand-in takes a cache that is there. */
    private boolean cacheAccepted = true;
    private final List<List<String>> started = Collections.synchronizedList(new ArrayList<>());

    private static AotStart.Program service(String id) {
        return new AotStart.Program(id, "app-" + id + ".jar", SERVICE_OPTIONS, List.of(ON_REFRESH), List.of("--app.pool-size=2", "--app.program=" + id));
    }

    @BeforeEach
    void install() throws IOException {
        // what a training start reads is judged by who may change it, so the folder of the test takes nothing on trust from the one above
        PrivateFolder.ensure(root, closedToThisProcess());
        lib = Files.createDirectories(root.resolve("lib"));
        etc = Files.createDirectories(root.resolve("etc"));
        driver = root.resolve("driver.jar");
        Files.createDirectories(lib.resolve("run"));
        for (AotStart.Program program : PROGRAMS) {
            Files.writeString(lib.resolve(program.jarFileName()), "first " + program.id());
        }
        for (RenderedFile file : callerStart(driver).argumentFiles()) {
            Files.writeString(Path.of(file.path()), file.content());
        }
    }

    private FileProtection closedToThisProcess() throws IOException {
        Set<UserPrincipal> administrators = FileKind.of(root).orElse(null) == FileKind.ACL
                ? Set.of(WellKnownAccounts.host().principal(root.getFileSystem(), WellKnownAccount.SYSTEM),
                        WellKnownAccounts.host().principal(root.getFileSystem(), WellKnownAccount.ADMINISTRATORS))
                : Set.of();
        return new FileProtection.Restricted(new AccessPolicy(Set.of(ProcessAccount.principal(root.getFileSystem())), Set.of(), administrators,
                AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.REPLACE_WITH_POLICY);
    }

    /** The extraction copies the JAR into the named folder; the training start writes the cache that its option names. */
    private ToolRunner jvm() {
        return command -> {
            List<String> arguments = command.command();
            started.add(arguments);
            if (arguments.contains("extract")) {
                Path jar = Path.of(arguments.get(arguments.indexOf("-jar") + 1));
                Path destination = Files.createDirectories(Path.of(arguments.getLast()));
                Files.copy(jar, destination.resolve(jar.getFileName().toString()));
                return result(0);
            }
            if (arguments.contains("-XX:AOTMode=on")) {
                return result(cacheAccepted ? 0 : 1);
            }
            Path cache = Path.of(valueOf(arguments, "-XX:AOTCacheOutput="));
            if (cacheMade) {
                Files.writeString(cache, "cache");
            }
            return result(trainingExit);
        };
    }

    private static ToolProcess.Result result(int exit) {
        ToolProcess.Captured none = new ToolProcess.Captured(new byte[0], false);
        return new ToolProcess.Result(OptionalInt.of(exit), none, none, false, false, true, List.of());
    }

    private static String valueOf(List<String> arguments, String option) {
        return arguments.stream().filter(word -> word.startsWith(option)).findFirst().orElseThrow().substring(option.length());
    }

    private AotStart start(ToolRunner runner, Function<AotStart.Program, AotStart.Training> training) {
        return new AotStart(runner, lib, new AotStart.Jvm("java", TOOL_OPTIONS, ToolProcess.Environment.inherited()), HEADER, PROGRAMS, training, LIMITS);
    }

    /** The services are trained by the caller, who may read the settings, the secrets and the driver; the tool always is. */
    private AotStart callerStart(Path jar) {
        return start(jvm(), program -> program.equals(TOOL)
                ? new AotStart.Training.AsCaller(Optional::empty)
                : new AotStart.Training.AsCaller(() -> TrainingInputs.refusal(etc, etc.resolve("secrets"),
                        List.of(jar, etc.resolve("application.yaml"), etc.resolve("local.yaml")),
                        List.of(etc.resolve("secrets").resolve("common"), etc.resolve("secrets").resolve(program.id())))));
    }

    private AotStart callerStart() {
        return callerStart(driver);
    }

    private AotStart accountStart(ToolRunner runner, String account) {
        AotStart.ServiceAccount named = new AotStart.ServiceAccount(account, List.of("runuser", "-u", account, "--"));
        return start(runner, program -> program.equals(TOOL) ? new AotStart.Training.AsCaller(Optional::empty) : new AotStart.Training.AsAccount(named));
    }

    /**
     * The account that owns what this process makes, which is what the training start of the stand-in leaves. It is not the user everywhere: an elevated administrator on
     * Windows makes files of the group of the administrators.
     */
    private String ownerOfNewFiles() throws IOException {
        UserPrincipal owner = Files.getOwner(Files.createTempFile(root, "owner", null));
        assertThat(root.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(owner.getName())).isEqualTo(owner);
        return owner.getName();
    }

    private static String slashed(Path path) {
        return path.toString().replace('\\', '/');
    }

    private Path argumentsFile(AotStart.Program program) {
        return lib.resolve("run").resolve(program.id() + ".args");
    }

    /** The file that the argument file of a program starts. */
    private Path named(AotStart.Program program) throws IOException {
        List<String> lines = argumentLines(program);
        return Path.of(lines.get(lines.indexOf("-jar") + 1).replace("\"", ""));
    }

    private List<String> argumentLines(AotStart.Program program) throws IOException {
        return Files.readAllLines(argumentsFile(program));
    }

    private Path installed(AotStart.Program program) {
        return Path.of(slashed(lib.resolve(program.jarFileName())));
    }

    private List<Path> builds(AotStart.Program program) throws IOException {
        try (Stream<Path> folders = Files.list(lib.resolve("run").resolve(program.id()))) {
            return folders.toList();
        }
    }

    private List<List<String>> trainings() {
        return started.stream().filter(command -> command.contains(ON_REFRESH)).toList();
    }

    // TODO-CASE the argument files without a cache are these bytes, in the native encoding of the host
    @Test
    void theArgumentFilesWithoutACache() {
        Charset nativeEncoding = Charset.forName(System.getProperty("native.encoding"));

        assertThat(callerStart().argumentFiles()).containsExactlyElementsOf(PROGRAMS.stream()
                .map(program -> new RenderedFile(slashed(lib) + "/run/" + program.id() + ".args",
                        "# " + HEADER + "\n-jar\n\"" + slashed(lib) + "/" + program.jarFileName() + "\"\n", nativeEncoding))
                .toList());
    }

    // TODO-CASE the argument file that names a cache is these bytes
    @Test
    void theArgumentFileWithACache() throws Exception {
        assertThat(callerStart().build()).isEmpty();

        Charset nativeEncoding = Charset.forName(System.getProperty("native.encoding"));
        for (AotStart.Program program : PROGRAMS) {
            List<Path> builds = builds(program);
            assertThat(builds).singleElement().satisfies(build -> assertThat(build.getFileName().toString()).matches("[0-9a-f]{64}-[0-9a-f]{8}"));
            String build = slashed(builds.getFirst());
            assertThat(argumentsFile(program)).content(nativeEncoding).isEqualTo("# " + HEADER + "\n"
                    + "\"-XX:AOTCache=" + build + "/app.aot\"\n"
                    + "-Xlog:disable\n"
                    + "-Xlog:all=warning:stderr\n"
                    + "-jar\n"
                    + "\"" + build + "/" + program.jarFileName() + "\"\n");
        }
    }

    // TODO-CASE a build switches each argument file to the extracted copy of the installed JAR and its cache, trained with the options and arguments of the program
    @Test
    void aBuildStartsTheExtractedProgramWithItsCache() throws Exception {
        assertThat(callerStart().build()).isEmpty();

        for (AotStart.Program program : PROGRAMS) {
            Path jar = named(program);
            assertThat(jar).hasSameTextualContentAs(lib.resolve(program.jarFileName())).isNotEqualTo(lib.resolve(program.jarFileName()));
            assertThat(argumentLines(program)).contains("\"-XX:AOTCache=" + slashed(jar.resolveSibling("app.aot")) + "\"", "-Xlog:disable",
                    "-Xlog:all=warning:stderr");
            assertThat(jar.resolveSibling("app.aot")).exists();
            assertThat(jar.resolveSibling("tmp")).doesNotExist();
        }
        assertThat(trainings()).hasSize(2).allSatisfy(command -> {
            String build = slashed(Path.of(command.get(command.indexOf("-jar") + 1)).getParent());
            String id = command.getLast().substring("--app.program=".length());
            assertThat(command).containsExactly("java", "-Duser.timezone=UTC", "-XX:+ExitOnOutOfMemoryError", "-XX:AOTCacheOutput=" + build + "/app.aot",
                    "-Djava.io.tmpdir=" + build + "/tmp", ON_REFRESH, "-jar", build + "/app-" + id + ".jar", "--app.pool-size=2", "--app.program=" + id);
        });
    }

    // TODO-CASE a program whose training start fails, whether or not it leaves a cache, or leaves none keeps starting from the installed JAR and is named
    @Test
    void aFailedTrainingLeavesAStartableProgram() throws Exception {
        trainingExit = 1;
        cacheMade = false;

        assertThat(callerStart().build()).extracting(AotStart.Uncached::program).containsExactly("mcp", "admin", "tool");
        for (AotStart.Program program : PROGRAMS) {
            assertThat(named(program)).isEqualTo(installed(program));
            assertThat(builds(program)).isEmpty();
        }

        cacheMade = true;
        assertThat(callerStart().build()).extracting(AotStart.Uncached::program).containsExactly("mcp", "admin", "tool");
        assertThat(named(MCP)).isEqualTo(installed(MCP));
        assertThat(builds(MCP)).isEmpty();
    }

    // TODO-CASE at every step of a replacement the argument files name a JAR that is there, and only unused builds are removed
    @Test
    void everyStepOfAReplacementCanStart() throws Exception {
        callerStart().build();
        Path first = named(MCP);

        Map<Path, byte[]> previous = callerStart().reset();
        assertThat(named(MCP)).isEqualTo(installed(MCP));
        assertThat(argumentLines(MCP)).noneMatch(line -> line.contains("AOTCache"));

        Files.writeString(lib.resolve(MCP.jarFileName()), "second");
        callerStart().build();
        assertThat(named(MCP)).hasContent("second");
        assertThat(first).as("the earlier build is untouched").hasContent("first mcp");

        Files.writeString(lib.resolve(MCP.jarFileName()), "first mcp");
        callerStart().restore(previous);
        assertThat(named(MCP)).isEqualTo(first);
        Path foreign = Files.createDirectories(first.getParent().resolveSibling("kept-by-the-operator"));

        callerStart().removeUnused();

        assertThat(builds(MCP)).containsExactlyInAnyOrder(first.getParent(), foreign);
    }

    // TODO-CASE a build over the same JAR keeps the cache that the JVM takes, and trains nothing
    @Test
    void theCacheOfTheSameJarIsKept() throws Exception {
        callerStart().build();
        Path first = named(MCP);
        callerStart().reset();
        started.clear();

        assertThat(callerStart().build()).isEmpty();

        assertThat(named(MCP)).isEqualTo(first);
        assertThat(builds(MCP)).containsExactly(first.getParent());
        assertThat(started).noneMatch(command -> command.stream().anyMatch(word -> word.startsWith("-XX:AOTCacheOutput=")));
        assertThat(started).filteredOn(command -> command.contains("-XX:AOTMode=on")).hasSize(3);
    }

    // TODO-CASE a kept cache stands beside a fresh extraction, and one that the JVM refuses is made anew
    @Test
    void onlyTheCacheOfAnEarlierBuildIsKept() throws Exception {
        callerStart().build();
        Path first = named(MCP);
        Files.writeString(first, "changed");
        Path added = Files.writeString(first.resolveSibling("added.jar"), "added");

        callerStart().build();

        assertThat(named(MCP)).isEqualTo(first).hasContent("first mcp");
        assertThat(added).doesNotExist();

        cacheAccepted = false;
        Files.writeString(first.resolveSibling("app.aot"), "refused");
        started.clear();
        assertThat(callerStart().build()).isEmpty();

        assertThat(named(MCP).resolveSibling("app.aot")).hasContent("cache");
        assertThat(builds(MCP)).hasSize(1);
        assertThat(started).filteredOn(command -> command.stream().anyMatch(word -> word.startsWith("-XX:AOTCacheOutput="))).hasSize(3);
    }

    // TODO-CASE the programs are built side by side on a host with two processors and the memory of the caller or more, else one after another
    @Test
    void fewProcessorsOrLittleMemoryBuildInTurn() {
        long limit = 8L * 1024 * 1024 * 1024;

        assertThat(AotStart.buildsAtOnce(2, limit, limit, 3)).isEqualTo(3);
        assertThat(AotStart.buildsAtOnce(1, 8 * limit, limit, 3)).isEqualTo(1);
        assertThat(AotStart.buildsAtOnce(16, limit - 1, limit, 3)).isEqualTo(1);
    }

    // TODO-CASE without what only an administrator can change, the refused services are not trained, and the tool is
    @Test
    void aRefusedProgramIsNotTrained() throws Exception {
        AotStart refused = start(jvm(), program -> new AotStart.Training.AsCaller(
                () -> program.equals(TOOL) ? Optional.empty() : Optional.of("no driver")));

        assertThat(refused.build()).extracting(AotStart.Uncached::program, AotStart.Uncached::refusal)
                .containsExactly(tuple("mcp", "no driver"), tuple("admin", "no driver"));

        assertThat(trainings()).isEmpty();
        assertThat(named(MCP)).isEqualTo(installed(MCP));
        assertThat(builds(MCP)).isEmpty();
        assertThat(named(TOOL).resolveSibling("app.aot")).hasContent("cache");
    }

    // TODO-CASE where the services have an account, their JVMs start as it, and no JVM of the caller takes their cache
    @Test
    void theServicesAreTrainedByTheirOwnAccount() throws Exception {
        String account = ownerOfNewFiles();

        assertThat(accountStart(jvm(), account).build()).isEmpty();

        assertThat(trainings()).hasSize(2).allSatisfy(command -> assertThat(command).startsWith("runuser", "-u", account, "--", "java"));
        // what starts as the caller and names a cache is the tool's alone
        assertThat(started).filteredOn(command -> !"runuser".equals(command.getFirst()))
                .allSatisfy(command -> assertThat(command).noneMatch(word -> word.contains("-XX:AOTCache")
                        && (word.contains("/run/mcp/") || word.contains("/run/admin/"))));
    }

    // TODO-CASE where the account of the services cannot be used, no service is trained or tried
    @Test
    void noServiceIsTrainedWithoutItsAccount() throws Exception {
        AotStart without = start(jvm(), program -> program.equals(TOOL)
                ? new AotStart.Training.AsCaller(Optional::empty)
                : new AotStart.Training.Unavailable("no account"));

        assertThat(without.build()).extracting(AotStart.Uncached::program).containsExactly("mcp", "admin");

        assertThat(started).noneMatch(command -> command.stream().anyMatch(word -> word.contains("/run/mcp/")));
    }

    // TODO-CASE the folder that the account of the services had is taken back with its mode, so a closed folder neither loses the cache nor stays behind
    @Test
    void theFolderOfTheAccountIsTakenBack() throws Exception {
        ToolRunner jvm = jvm();
        ToolRunner closing = command -> {
            ToolProcess.Result result = jvm.run(command);
            if ("runuser".equals(command.command().getFirst()) && command.command().contains(ON_REFRESH)) {
                Path output = Path.of(valueOf(command.command(), "-Djava.io.tmpdir="));
                Files.writeString(Files.createDirectories(output.resolve("below").resolve("deeper")).resolve("left"), "left");
                if (Files.getFileStore(output).supportsFileAttributeView(PosixFileAttributeView.class)) {
                    Files.setPosixFilePermissions(output, Set.of());
                }
            }
            return result;
        };

        assertThat(accountStart(closing, ownerOfNewFiles()).build()).isEmpty();

        Path build = named(MCP).getParent();
        assertThat(build.resolve("app.aot")).hasContent("cache");
        try (Stream<Path> left = Files.list(build)) {
            assertThat(left).noneMatch(path -> String.valueOf(path.getFileName()).startsWith("tmp"));
        }
    }

    // TODO-CASE no service is trained with a driver or a folder of secrets that is reached through a link
    @Test
    void noServiceIsTrainedThroughALink() throws Exception {
        Path real = Files.createDirectory(root.resolve("real"));
        Files.writeString(real.resolve("driver.jar"), "driver");
        Path linked = root.resolve("linked");
        LinkFixtures.directoryLink(linked, real);

        assertThat(callerStart(linked.resolve("driver.jar")).build()).extracting(AotStart.Uncached::program).containsExactly("mcp", "admin");

        Files.createDirectory(etc.resolve("secrets"));
        LinkFixtures.directoryLink(etc.resolve("secrets").resolve("common"), real);
        assertThat(callerStart().build()).extracting(AotStart.Uncached::program).containsExactly("mcp", "admin");

        assertThat(trainings()).isEmpty();
    }

    // TODO-CASE services are trained with secrets of the caller, and none with a settings file that another account can change
    @Test
    void noServiceIsTrainedWithSettingsThatOthersChange() throws Exception {
        Path common = Files.createDirectories(etc.resolve("secrets").resolve("common"));
        Files.writeString(common.resolve("app.password"), "test-only");
        Path local = Files.writeString(etc.resolve("local.yaml"), "a: b\n");
        assertThat(callerStart().build()).isEmpty();

        ForeignAccess.grantReadWrite(local);
        callerStart().reset();
        started.clear();
        // the earlier caches are kept without a training start, so they are taken away
        for (AotStart.Program program : PROGRAMS) {
            for (Path build : builds(program)) {
                Files.delete(build.resolve("app.aot"));
            }
        }

        List<AotStart.Uncached> uncached = callerStart().build();

        assertThat(uncached).extracting(AotStart.Uncached::program).containsExactly("mcp", "admin");
        assertThat(uncached).allSatisfy(each -> assertThat(each.refusal()).startsWith(local + ": "));
        // what was refused stays refused, so another run is not what is advised
        assertThat(AotStart.explain(uncached)).contains("mcp, admin", local.toString(), "changes nothing").doesNotContain("to retry", "a: b");
        assertThat(trainings()).isEmpty();
    }

    // TODO-CASE a path that cannot be looked at is not taken for a free one: no service is trained, and the path is named
    @Test
    void noServiceIsTrainedPastAPathThatCannotBeLookedAt() throws Exception {
        // longer than a name can be, so the file system refuses to say whether anything is there
        Path unknown = root.resolve("d".repeat(300));

        List<AotStart.Uncached> uncached = callerStart(unknown).build();

        assertThat(uncached).extracting(AotStart.Uncached::program).containsExactly("mcp", "admin");
        assertThat(uncached).allSatisfy(each -> assertThat(each.refusal()).startsWith(unknown + ": "));
        assertThat(trainings()).isEmpty();
    }

    // TODO-CASE a folder of secrets that cannot be listed refuses the programs that read it and names it
    @Test
    void aSecretFolderThatCannotBeListedRefusesItsReader() throws Exception {
        Path closed = Files.createDirectories(etc.resolve("secrets").resolve("mcp").resolve("closed"));

        try (AccessDenials.Denial denied = AccessDenials.denyListing(closed)) {
            List<AotStart.Uncached> uncached = callerStart().build();

            assertThat(uncached).singleElement().satisfies(each -> {
                assertThat(each.program()).isEqualTo("mcp");
                assertThat(each.refusal()).startsWith(closed + ": ");
            });
            for (AotStart.Program program : List.of(ADMIN, TOOL)) {
                assertThat(named(program).resolveSibling("app.aot")).hasContent("cache");
            }
            assertThat(denied).isNotNull();
        }
    }

    // TODO-CASE a folder below the builds that cannot be listed ends no build with an exception: no program changes over
    @Test
    void aFolderBelowTheBuildsThatCannotBeListedKeepsTheInstalledJars() throws Exception {
        try (AccessDenials.Denial denied = AccessDenials.denyListing(Files.createDirectory(lib.resolve("run").resolve("closed")))) {
            assertThat(callerStart().build()).extracting(AotStart.Uncached::program, AotStart.Uncached::refusal)
                    .containsExactly(tuple("mcp", null), tuple("admin", null), tuple("tool", null));
            assertThat(denied).isNotNull();
        }
    }

    // TODO-CASE names that no argument file can hold, two programs with one id and a header of two lines are refused
    @Test
    void whatNoArgumentFileCanHoldIsRefused() {
        assertThatThrownBy(() -> service("a/b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service("..")).isInstanceOf(IllegalArgumentException.class);
        AotStart.Jvm java = new AotStart.Jvm("java", List.of(), ToolProcess.Environment.inherited());
        assertThatThrownBy(() -> new AotStart(jvm(), lib, java, HEADER, List.of(MCP, MCP), _ -> new AotStart.Training.Unavailable("x"), LIMITS))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AotStart(jvm(), lib, java, "a\nb", PROGRAMS, _ -> new AotStart.Training.Unavailable("x"), LIMITS))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
