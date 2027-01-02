// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import io.github.jaeseongs95.commons.test.HostShells;
import io.github.jaeseongs95.commons.test.LinkFixtures;
import io.github.jaeseongs95.commons.test.LoopbackPorts;
import io.github.jaeseongs95.commons.test.ScriptRun;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The sh fragments, run: each test assembles a script around them and asks the script. Skipped where the host has no sh (or no bash). */
@VeridgerKind("INT")
class ShScriptFragmentsTest {
    private static final String CHECKS = """
            #!/bin/sh
            set -eu
            umask 077
            PATH=/usr/bin:/bin:$PATH
            die() { echo "test.sh: $*" >&2; exit 1; }
            SIG_DIR=
            RELEASE_SIGNING_KEY=${TEST_KEY:-}
            # @include release-names
            # @include release-verify
            # @include plain-path
            action=$1
            shift
            case $action in
              repo) is_repo "$1" ;;
              tag) is_release_tag "$1" ;;
              signature) verify_release_signature "$1" "$2" ;;
              version) verify_release_version "$1" "$2"; echo "resolved $RESOLVED_TAG" ;;
              digest) require_sha256_tool; verify_sha256_entry "$1" "$2" "$3" ;;
              path) check_no_symlink_ancestors "$1" "the path" ;;
              copy) copy_regular_no_link "$1" "$2" "the file" ;;
            esac
            """;

    @TempDir
    Path temporary;

    private Path folder;

    @BeforeEach
    void theFolderWithoutLinks() throws IOException {
        folder = temporary.toRealPath();
    }

    private static String slashes(Path path) {
        return path.toString().replace('\\', '/');
    }

    private Path script(String template, List<String> fragments, Map<String, String> values) throws IOException {
        return Files.writeString(folder.resolve("test.sh"), AssembleScriptTask.assembled(template, false, fragments, values));
    }

    private ScriptRun checks(Map<String, String> environment, String... arguments) throws IOException, InterruptedException {
        var sh = HostShells.posix().or(HostShells::gitSh);
        Assumptions.assumeTrue(sh.isPresent(), "no sh on this host");
        Path script = script(CHECKS, List.of("release-names", "release-verify", "plain-path"), Map.of("SIGNER", SignedSums.SIGNER));
        return ScriptRun.bash(sh.orElseThrow(), script, folder, environment, arguments);
    }

    private static void refused(String reason, ScriptRun run) {
        assertNotEquals(0, run.exit(), run.output().toString());
        assertTrue(String.join("\n", run.output()).contains(reason), run.output().toString());
    }

    private static void accepted(ScriptRun run) {
        assertEquals(0, run.exit(), run.output().toString());
    }

    // TODO-CASE the sh fragment accepts the signature of the pinned key and refuses another key, changed bytes and no signature
    @Test
    void onlyTheSignatureOfThePinnedKeyIsAccepted() throws Exception {
        Path sums = Files.writeString(folder.resolve("SHA256SUMS"), "# test-release v1.2.3\n");
        String pinned = SignedSums.key(folder.resolve("pinned"));
        SignedSums.key(folder.resolve("other"));
        Path signature = folder.resolve("SHA256SUMS.sig");
        Map<String, String> key = Map.of("TEST_KEY", pinned);

        refused("unsigned releases are refused", checks(key, "signature", slashes(sums), slashes(signature)));

        SignedSums.sign(folder.resolve("pinned"), sums);
        accepted(checks(key, "signature", slashes(sums), slashes(signature)));

        Files.writeString(sums, "# test-release v9.9.9\n");
        refused("invalid SHA256SUMS signature", checks(key, "signature", slashes(sums), slashes(signature)));

        Files.delete(signature);
        SignedSums.sign(folder.resolve("other"), sums);
        refused("invalid SHA256SUMS signature", checks(key, "signature", slashes(sums), slashes(signature)));
    }

    // TODO-CASE the sh fragment refuses a list of another release and a first line that names no release
    @Test
    void theListMustNameTheReleaseThatWasAskedFor() throws Exception {
        Path sums = Files.writeString(folder.resolve("SHA256SUMS"), "# test-release v1.2.3\r\n");

        ScriptRun latest = checks(Map.of(), "version", slashes(sums), "latest");
        accepted(latest);
        assertTrue(latest.output().contains("resolved v1.2.3"), latest.output().toString());
        accepted(checks(Map.of(), "version", slashes(sums), "v1.2.3"));
        refused("belongs to v1.2.3, not v1.2.4", checks(Map.of(), "version", slashes(sums), "v1.2.4"));

        Files.writeString(sums, "# another-release v1.2.3\n");
        refused("first line is not", checks(Map.of(), "version", slashes(sums), "latest"));
        Files.writeString(sums, "# test-release v01.2.3\n");
        refused("first line is not", checks(Map.of(), "version", slashes(sums), "latest"));
    }

    // TODO-CASE the sh fragment accepts a file of the listed digest and refuses other bytes and a name that is not listed
    @Test
    void aFileMustHaveTheListedDigest() throws Exception {
        Path file = Files.writeString(folder.resolve("a.jar"), "content");
        Path sums = Files.writeString(folder.resolve("SHA256SUMS"), "# test-release v1.2.3\n\n" + SignedSums.sha256("content") + " *a.jar\r\n");

        accepted(checks(Map.of(), "digest", slashes(sums), slashes(file), "a.jar"));
        refused("has no entry for b.jar", checks(Map.of(), "digest", slashes(sums), slashes(file), "b.jar"));
        Files.writeString(file, "other content");
        refused("SHA-256 verification failed for a.jar", checks(Map.of(), "digest", slashes(sums), slashes(file), "a.jar"));
    }

    // TODO-CASE the sh fragment refuses the whole SHA256SUMS for one bad line even when the wanted entry is good
    @ParameterizedTest
    @ValueSource(strings = {"abc  b.jar", "{d}  ../b.jar", "{d}  b.jar more", "{d}  CON.jar", "{d}  b.", "{d}  A.JAR", "# hidden\r{d}  b.jar", "{d}"})
    void aBadLineRefusesTheList(String line) throws Exception {
        String digest = SignedSums.sha256("content");
        Path file = Files.writeString(folder.resolve("a.jar"), "content");
        Path sums = Files.writeString(folder.resolve("SHA256SUMS"), digest + "  a.jar\n" + line.replace("{d}", digest) + "\n");

        refused("SHA256SUMS has a malformed line", checks(Map.of(), "digest", slashes(sums), slashes(file), "a.jar"));
    }

    // TODO-CASE the sh fragment refuses a path through a linked folder and accepts the same file by its own path
    @Test
    void aPathThroughALinkIsRefused() throws Exception {
        Path real = Files.createDirectory(folder.resolve("real"));
        Path file = Files.writeString(real.resolve("file"), "content");
        LinkFixtures.directoryLink(folder.resolve("link"), real);

        accepted(checks(Map.of(), "path", slashes(file)));
        refused("crosses a symbolic link", checks(Map.of(), "path", slashes(folder.resolve("link").resolve("file"))));
        refused("crosses a symbolic link", checks(Map.of(), "path", "link/file"));
    }

    // TODO-CASE the sh fragment copies a plain file and refuses a link to a file and a folder
    @Test
    void onlyAPlainFileIsCopied() throws Exception {
        Path file = Files.writeString(folder.resolve("file"), "content");

        accepted(checks(Map.of(), "copy", slashes(file), slashes(folder.resolve("copy"))));
        assertEquals("content", Files.readString(folder.resolve("copy")));
        refused("not a regular file", checks(Map.of(), "copy", slashes(folder), slashes(folder.resolve("none"))));

        Path link = LinkFixtures.symbolicLinkOrSkip(folder.resolve("link"), file);
        refused("not a regular file", checks(Map.of(), "copy", slashes(link), slashes(folder.resolve("none"))));
    }

    // TODO-CASE the sh fragment takes an owner and name only as a whole value without traversal
    @ParameterizedTest
    @CsvSource({"owner/name, 0", "o.w_n-er/na.me, 0", "owner, 1", "owner/name/more, 1", "../name, 1", "owner/.., 1", "/name, 1", "owner/, 1", "own er/name, 1"})
    void aRepositoryIsOneOwnerAndOneName(String value, int exit) throws Exception {
        assertEquals(exit, checks(Map.of(), "repo", value).exit(), value);
    }

    // TODO-CASE the sh fragment takes a release tag of three numbers without leading zeros
    @ParameterizedTest
    @CsvSource({"v1.2.3, 0", "v0.0.10, 0", "1.2.3, 1", "v1.2, 1", "v1.2.3.4, 1", "v01.2.3, 1", "v1.02.3, 1", "v1..3, 1", "v1.2.3-rc1, 1", "v1234567890.1.1, 1"})
    void aReleaseTagIsThreeNumbers(String value, int exit) throws Exception {
        assertEquals(exit, checks(Map.of(), "tag", value).exit(), value);
    }

    // TODO-CASE the words of JAVA_OPTS become arguments in their order, as they are written, before what was there
    @Test
    void theWordsOfJavaOptsAreTakenLiterally() throws Exception {
        var sh = HostShells.posix().or(HostShells::gitSh);
        Assumptions.assumeTrue(sh.isPresent(), "no sh on this host");
        Files.writeString(folder.resolve("one"), "");
        Path script = script("""
                #!/bin/sh
                set -eu
                set -- "the last"
                # @include java-opts
                for word in "$@"; do echo "[$word]"; done
                """, List.of("java-opts"), Map.of());

        ScriptRun run = ScriptRun.bash(sh.orElseThrow(), script, folder, Map.of("JAVA_OPTS", "  -Da=1 \t -Db=*\n'q'  "));

        accepted(run);
        assertEquals(List.of("[-Da=1]", "[-Db=*]", "['q']", "[the last]"), run.output());
    }

    // TODO-CASE the health check of the bash fragment succeeds for status 200 only and fails when nothing listens
    @Test
    void onlyAServerThatAnswers200IsUp() throws Exception {
        var bash = HostShells.bash().or(HostShells::gitSh);
        Assumptions.assumeTrue(bash.isPresent(), "no bash on this host");
        Path script = script("""
                #!/bin/bash
                set -eu
                # @include http-up
                http_up "$1" "$2" 30
                """, List.of("http-up"), Map.of());
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            server.createContext("/healthz", exchange -> {
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            server.createContext("/down", exchange -> {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
            });
            server.start();
            String port = Integer.toString(server.getAddress().getPort());

            accepted(ScriptRun.bash(bash.orElseThrow(), script, folder, Map.of(), port, "/healthz"));
            assertNotEquals(0, ScriptRun.bash(bash.orElseThrow(), script, folder, Map.of(), port, "/down").exit());
        } finally {
            server.stop(0);
        }

        assertNotEquals(0, ScriptRun.bash(bash.orElseThrow(), script, folder, Map.of(), Integer.toString(LoopbackPorts.next()), "/healthz").exit());
    }
}
