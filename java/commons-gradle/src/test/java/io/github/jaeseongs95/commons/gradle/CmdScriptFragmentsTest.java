// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jaeseongs95.commons.test.ChildProcesses;
import io.github.jaeseongs95.commons.test.HostShells;
import io.github.jaeseongs95.commons.test.LinkFixtures;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The cmd fragments, run: each test assembles a script around them and asks the script. Skipped where the host has no cmd.exe. */
@VeridgerKind("INT")
class CmdScriptFragmentsTest {
    private static final Duration LIMIT = Duration.ofSeconds(60);

    private static final String CHECKS = """
            @echo off
            setlocal EnableExtensions DisableDelayedExpansion
            for /f "delims==" %%V in ('set T_ 2^>nul') do set "%%V="
            set "T_FINDSTR=%SystemRoot%\\System32\\findstr.exe"
            set "T_CERTUTIL=%SystemRoot%\\System32\\certutil.exe"
            set "T_SSHKEYGEN=%SystemRoot%\\System32\\OpenSSH\\ssh-keygen.exe"
            set "T_STAGE=%TEST_STAGE%"
            if defined TEST_ABSENT_OK set "T_ABSENT_OK=1"
            if defined TEST_ABSOLUTE_ONLY set "T_ABSOLUTE_ONLY=1"
            goto :act_%~1
            :act_repo
            set "T_CHK=%TEST_VALUE%"
            call :check_repo || exit /b 1
            exit /b 0
            :act_tag
            set "T_CHK=%TEST_VALUE%"
            call :check_tag || exit /b 1
            exit /b 0
            :act_signature
            call :verify_sig_and_tag "%TEST_VALUE%" || exit /b 1
            echo resolved %T_RESOLVED_TAG%
            exit /b 0
            :act_digest
            call :read_manifest || exit /b 1
            call :verify_staged_hash "%TEST_VALUE%" || exit /b 1
            exit /b 0
            :act_path
            set "T_CHK=%TEST_VALUE%"
            call :check_path "the path" || exit /b 1
            echo kind %T_KIND%
            exit /b 0
            :act_copy
            set "T_CHK=%TEST_VALUE%"
            call :copy_plain "copied" || exit /b 1
            exit /b 0
            rem @include release-names
            rem @include release-verify
            rem @include plain-path
            """;

    private record Run(int exit, String output) {
    }

    @TempDir
    Path temporary;

    private Path folder;
    private Path stage;

    @BeforeEach
    void theStage() throws IOException {
        folder = temporary.toRealPath();
        stage = Files.createDirectory(folder.resolve("stage"));
    }

    private Run checks(String action, String value, Map<String, String> environment) throws IOException, InterruptedException {
        Map<String, String> all = new HashMap<>(environment);
        all.put("TEST_STAGE", stage.toString());
        all.put("TEST_VALUE", value);
        return run(CHECKS, List.of("release-names", "release-verify", "plain-path"),
                Map.of("SIGNER", SignedSums.SIGNER, "P", "T", "SCRIPT", "test.cmd"), all, action);
    }

    private Run run(String template, List<String> fragments, Map<String, String> values, Map<String, String> environment, String... arguments)
            throws IOException, InterruptedException {
        var cmd = HostShells.cmd();
        Assumptions.assumeTrue(cmd.isPresent(), "no cmd.exe on this host");
        Path script = Files.writeString(folder.resolve("test.cmd"), AssembleScriptTask.assembled(template, true, fragments, values));
        Path output = folder.resolve("output");
        var command = new ArrayList<>(List.of(cmd.orElseThrow().toString(), "/d", "/c", script.toString()));
        command.addAll(List.of(arguments));
        ProcessBuilder builder = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
        builder.environment().putAll(environment);
        try (ChildProcesses children = new ChildProcesses(LIMIT)) {
            Process process = children.start(builder);
            process.getOutputStream().close();
            if (!process.waitFor(LIMIT.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new AssertionError("the script did not end within " + LIMIT);
            }
            return new Run(process.exitValue(), Files.readString(output, StandardCharsets.ISO_8859_1));
        }
    }

    private static void refused(String reason, Run run) {
        assertNotEquals(0, run.exit(), run.output());
        assertTrue(run.output().contains(reason), run.output());
    }

    private static void accepted(Run run) {
        assertEquals(0, run.exit(), run.output());
    }

    // TODO-CASE the cmd fragment accepts the signature of the pinned key and refuses another key, another release and no signature
    @Test
    void onlyTheSignedListOfTheAskedReleaseIsAccepted() throws Exception {
        Path sums = Files.writeString(stage.resolve("SHA256SUMS"), "# test-release v1.2.3\n");
        String pinned = SignedSums.key(folder.resolve("pinned"));
        SignedSums.key(folder.resolve("other"));
        Map<String, String> key = Map.of("RELEASE_SIGNING_KEY", pinned);

        refused("unsigned releases are refused", checks("signature", "latest", key));

        SignedSums.sign(folder.resolve("pinned"), sums);
        Run latest = checks("signature", "latest", key);
        accepted(latest);
        assertTrue(latest.output().contains("resolved v1.2.3"), latest.output());
        accepted(checks("signature", "v1.2.3", key));
        refused("signed SHA256SUMS belongs to v1.2.3, not v1.2.4", checks("signature", "v1.2.4", key));

        Files.delete(stage.resolve("SHA256SUMS.sig"));
        SignedSums.sign(folder.resolve("other"), sums);
        refused("invalid SHA256SUMS signature", checks("signature", "latest", key));
    }

    // TODO-CASE the cmd fragment accepts a file of the listed digest and refuses other bytes and a name that is not listed
    @Test
    void aFileMustHaveTheListedDigest() throws Exception {
        Path file = Files.writeString(stage.resolve("a.jar"), "content");
        Files.writeString(stage.resolve("SHA256SUMS"), "# test-release v1.2.3\n\n" + SignedSums.contentSha256() + " *a.jar\r\n");

        accepted(checks("digest", "a.jar", Map.of()));
        refused("has no entry for b.jar", checks("digest", "b.jar", Map.of()));
        Files.writeString(file, "other content");
        refused("SHA-256 verification failed for a.jar", checks("digest", "a.jar", Map.of()));
    }

    // TODO-CASE the cmd fragment refuses the whole SHA256SUMS for one bad line even when the wanted entry is good
    @ParameterizedTest
    @ValueSource(strings = {"abc  b.jar", "{d}  ../b.jar", "{d}  b.jar more", "{d}  CON.jar", "{d}  b.", "{d}  A.JAR", "# hidden\r{d}  b.jar", "{d}", "{d}  b(1).jar"})
    void aBadLineRefusesTheList(String line) throws Exception {
        String digest = SignedSums.contentSha256();
        Files.writeString(stage.resolve("a.jar"), "content");
        Files.writeString(stage.resolve("SHA256SUMS"), "# test-release v1.2.3\n" + digest + "  a.jar\n" + line.replace("{d}", digest) + "\n");

        refused("SHA256SUMS has", checks("digest", "a.jar", Map.of()));
    }

    // TODO-CASE the cmd fragment refuses a path through a linked folder, a missing part and special characters
    @Test
    void aPathThroughALinkIsRefused() throws Exception {
        Path real = Files.createDirectory(folder.resolve("real"));
        Path file = Files.writeString(real.resolve("file"), "content");
        LinkFixtures.directoryLink(folder.resolve("link"), real);

        accepted(checks("path", file.toString(), Map.of()));
        refused("crosses a link or junction", checks("path", folder.resolve("link").resolve("file").toString(), Map.of()));
        refused("crosses a link or junction", checks("path", "link\\..\\real\\file", Map.of()));
        refused("does not exist", checks("path", real.resolve("none").toString(), Map.of()));
        refused("refused path or character", checks("path", real + "\\a&b", Map.of()));
        refused("refused path or character", checks("path", "\\\\server\\share\\file", Map.of()));
    }

    // TODO-CASE the cmd fragment accepts a missing part only when asked to and a relative path only when not asked to refuse it
    @Test
    void theScriptChoosesWhetherAPartMayBeAbsentAndWhetherThePathIsAbsolute() throws Exception {
        Files.writeString(folder.resolve("file"), "content");
        String missing = folder.resolve("none").resolve("below").toString();

        Run absent = checks("path", missing, Map.of("TEST_ABSENT_OK", "1"));
        accepted(absent);
        assertTrue(absent.output().contains("kind absent"), absent.output());
        accepted(checks("path", "file", Map.of()));
        refused("must be an absolute drive path", checks("path", "file", Map.of("TEST_ABSOLUTE_ONLY", "1")));
        accepted(checks("path", folder.resolve("file").toString(), Map.of("TEST_ABSOLUTE_ONLY", "1")));
    }

    // TODO-CASE the cmd fragment copies a plain file into the stage and refuses a folder and a file behind a link
    @Test
    void onlyAPlainFileIsCopied() throws Exception {
        Path real = Files.createDirectory(folder.resolve("real"));
        Path file = Files.writeString(real.resolve("file"), "content");
        LinkFixtures.directoryLink(folder.resolve("link"), real);

        refused("crosses a link or junction", checks("copy", folder.resolve("link").resolve("file").toString(), Map.of()));
        refused("is not a regular file", checks("copy", real.toString(), Map.of()));
        assertTrue(Files.notExists(stage.resolve("copied")));
        accepted(checks("copy", file.toString(), Map.of()));
        assertEquals("content", Files.readString(stage.resolve("copied")));
    }

    // TODO-CASE the cmd fragment takes an owner and name only as a whole value without traversal
    @ParameterizedTest
    @CsvSource({"owner/name, 0", "o.w_n-er/na.me, 0", "owner, 1", "owner/name/more, 1", "../name, 1", "owner/.., 1", "/name, 1", "owner/, 1", "own er/name, 1"})
    void aRepositoryIsOneOwnerAndOneName(String value, int exit) throws Exception {
        assertEquals(exit, checks("repo", value, Map.of()).exit(), value);
    }

    // TODO-CASE the cmd fragment takes a release tag of three numbers without leading zeros
    @ParameterizedTest
    @CsvSource({"v1.2.3, 0", "v0.0.10, 0", "1.2.3, 1", "v1.2, 1", "v1.2.3.4, 1", "v01.2.3, 1", "v1.02.3, 1", "v1..3, 1", "v1.2.3-rc1, 1", "v1234567890.1.1, 1"})
    void aReleaseTagIsThreeNumbers(String value, int exit) throws Exception {
        assertEquals(exit, checks("tag", value, Map.of()).exit(), value);
    }

    private static final String DOWNLOAD = """
            @echo off
            setlocal EnableExtensions DisableDelayedExpansion
            for /f "delims==" %%V in ('set T_ 2^>nul') do set "%%V="
            set "T_CURL=%SystemRoot%\\System32\\curl.exe"
            if defined TEST_CURL set "T_CURL=%TEST_CURL%"
            set "T_STAGE=%TEST_STAGE%"
            call :release_url "%~1" "%~2" || exit /b 1
            call :fetch "%~3" %~4 || exit /b 1
            exit /b 0
            rem @include release-fetch
            """;

    private static final String STAGE = """
            @echo off
            setlocal EnableExtensions DisableDelayedExpansion
            for /f "delims==" %%V in ('set T_ 2^>nul') do set "%%V="
            set "T_FINDSTR=%SystemRoot%\\System32\\findstr.exe"
            set "T_ICACLS=%SystemRoot%\\System32\\icacls.exe"
            set "T_WHOAMI=%SystemRoot%\\System32\\whoami.exe"
            rem A variable of this name replaces the numbers of the interpreter, so the name of the folder is known.
            set "RANDOM=7"
            set "SystemRoot=%TEST_WINDOWS%"
            rem A variable of the caller that a name of the fragment must not replace.
            set "T_NAME=kept"
            call :make_stage || goto :failed
            if not "%T_NAME%"=="kept" goto :failed
            echo inside> "%T_STAGE%\\file"
            if defined TEST_LINK move "%TEST_LINK%" "%T_STAGE%\\link" >nul
            if not defined TEST_KEEP call :remove_stage
            exit /b 0
            :failed
            call :remove_stage
            exit /b 1
            rem @include plain-path
            rem @include private-stage
            """;

    private static final String STAGE_FOLDER = "probe-stage-7-7-7";

    private Run download(ReleaseServer server, String address, String version, String name, String most) throws IOException, InterruptedException {
        Map<String, String> environment = new HashMap<>(server.environment());
        environment.put("TEST_STAGE", stage.toString());
        return run(DOWNLOAD, List.of("release-fetch"), Map.of("P", "T", "SCRIPT", "test.cmd"), environment, address, version, name, most);
    }

    // TODO-CASE the cmd fragment downloads a file of the asked release over HTTPS and fails for a failed, cut off or too large answer
    @Test
    void onlyAWholeAnswerIsADownload() throws Exception {
        try (ReleaseServer server = new ReleaseServer(folder)) {
            server.file("/releases/latest/download/a.jar", "newest");
            server.file("/releases/download/v1.2.3/b.jar", "asked");
            server.cutOffLatestCutJar();

            accepted(download(server, server.base(), "latest", "a.jar", "0"));
            assertEquals("newest", Files.readString(stage.resolve("a.jar")));
            accepted(download(server, server.base(), "v1.2.3", "b.jar", "5"));
            assertEquals("asked", Files.readString(stage.resolve("b.jar")));
            refused("failed to download none.jar", download(server, server.base(), "latest", "none.jar", "0"));
            refused("failed to download cut.jar", download(server, server.base(), "latest", "cut.jar", "0"));
            refused("failed to download a.jar", download(server, server.base(), "latest", "a.jar", "5"));
        }
    }

    // TODO-CASE the cmd fragment asks nothing over plain HTTP, neither at the address given nor at one a redirect names
    @Test
    void nothingIsDownloadedInTheClear() throws Exception {
        try (ReleaseServer server = new ReleaseServer(folder)) {
            server.file("/moved", "moved");
            server.redirect("/releases/latest/download/secure.jar", server.base() + "/moved");
            server.redirect("/releases/latest/download/clear.jar", server.plainBase() + "/moved");

            accepted(download(server, server.base(), "latest", "secure.jar", "0"));
            refused("failed to download clear.jar", download(server, server.base(), "latest", "clear.jar", "0"));
            refused("failed to download a.jar", download(server, server.plainBase(), "latest", "a.jar", "0"));
            assertEquals(List.of(), server.askedInTheClear);
        }
    }

    // TODO-CASE the cmd fragment says which curl is missing and downloads nothing
    @Test
    void curlHasToBeThere() throws Exception {
        String none = folder.resolve("none.exe").toString();

        refused("missing", run(DOWNLOAD, List.of("release-fetch"), Map.of("P", "T", "SCRIPT", "test.cmd"),
                Map.of("TEST_CURL", none, "TEST_STAGE", stage.toString()), "https://127.0.0.1:1", "latest", "a.jar", "0"));
    }

    /**
     * Runs the stage routines with a "Windows folder" that already has a folder of the name, so that the folder is made in
     * LOCALAPPDATA: the one of the Windows folder admits only administrators.
     */
    private Run makeStage(Path localData, Map<String, String> more) throws IOException, InterruptedException {
        Path windows = Files.createDirectories(folder.resolve("windows").resolve(STAGE_FOLDER)).getParent();
        Map<String, String> environment = new HashMap<>(more);
        environment.put("TEST_WINDOWS", windows.toString());
        environment.put("LOCALAPPDATA", localData.toString());
        return run(STAGE, List.of("plain-path", "private-stage"), Map.of("P", "T", "SCRIPT", "test.cmd", "STAGE_NAME", "probe-stage"), environment);
    }

    // TODO-CASE the cmd fragment makes a folder that only its user, the system and administrators may use and removes it
    @Test
    void thePrivateFolderIsClosedAndDoesNotOutliveTheScript() throws Exception {
        Path local = Files.createDirectory(folder.resolve("local"));
        Path outer = local.resolve(STAGE_FOLDER);

        accepted(makeStage(local, Map.of("TEST_KEEP", "1")));
        assertEquals("inside", Files.readString(outer.resolve("files").resolve("file")).strip());
        AclFileAttributeView view = Files.getFileAttributeView(outer, AclFileAttributeView.class);
        Set<String> principals = view.getAcl().stream().map(entry -> entry.principal().getName().toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        assertEquals(3, principals.size(), principals.toString());
        String user = System.getProperty("user.name").toLowerCase(Locale.ROOT);
        assertTrue(principals.stream().anyMatch(name -> name.endsWith("\\" + user)), principals.toString());

        Path second = Files.createDirectory(folder.resolve("second"));
        accepted(makeStage(second, Map.of()));
        assertTrue(Files.notExists(second.resolve(STAGE_FOLDER)));
    }

    // TODO-CASE the cmd fragment takes no folder or link that is already there and leaves it as it was
    @Test
    void aFolderThatIsAlreadyThereIsNeitherUsedNorRemoved() throws Exception {
        Path local = Files.createDirectory(folder.resolve("local"));
        Path kept = Files.writeString(Files.createDirectory(local.resolve(STAGE_FOLDER)).resolve("kept"), "content");

        refused("could not create a staging directory", makeStage(local, Map.of()));
        assertTrue(Files.exists(kept));

        Path other = Files.createDirectory(folder.resolve("other"));
        Path outside = Files.createDirectory(folder.resolve("outside"));
        LinkFixtures.directoryLink(other.resolve(STAGE_FOLDER), outside);
        refused("could not create a staging directory", makeStage(other, Map.of()));
        assertTrue(Files.exists(other.resolve(STAGE_FOLDER)));
        try (Stream<Path> entries = Files.list(outside)) {
            assertEquals(List.of(), entries.toList());
        }
    }

    // TODO-CASE the cmd fragment makes nothing through a linked folder and its removal does not follow a link
    @Test
    void aLinkIsNeverFollowed() throws Exception {
        Path real = Files.createDirectory(folder.resolve("real"));
        LinkFixtures.directoryLink(folder.resolve("linked"), real);

        refused("crosses a link or junction", makeStage(folder.resolve("linked"), Map.of()));
        assertTrue(Files.notExists(real.resolve(STAGE_FOLDER)));

        Path outside = Files.createDirectory(folder.resolve("outside"));
        Path kept = Files.writeString(outside.resolve("kept"), "content");
        Path link = folder.resolve("link");
        LinkFixtures.directoryLink(link, outside);
        accepted(makeStage(real, Map.of("TEST_LINK", link.toString())));
        assertTrue(Files.notExists(link, LinkOption.NOFOLLOW_LINKS));
        assertTrue(Files.notExists(real.resolve(STAGE_FOLDER)));
        assertTrue(Files.exists(kept));
    }
}
