// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rules of workflows, of the Gradle wrapper and of scripts. */
@VeridgerKind("UNIT")
class WorkflowAndScriptRulesTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    // TODO-CASE an action that is not pinned to a commit with its version is found
    @Test
    void actionsArePinned(@TempDir Path dir) throws IOException {
        Path clean = workflow(dir, "clean.yml", """
                - uses: owner/action@%1$s # v1.2.3
                  uses: owner/action/sub/path@%1$s # v1.0.0
                - uses: ./.github/workflows/local.yml
                """.formatted(SHA));
        Path planted = workflow(dir, "planted.yml", """
                - uses: owner/action@v1
                - uses: owner/action@%1$s
                - uses: owner/action@0123456 # v1.2.3
                - uses: owner/action@%1$s # v1
                """.formatted(SHA));

        assertThat(WorkflowRules.unpinnedActions(List.of(clean))).isEmpty();
        assertThat(WorkflowRules.unpinnedActions(List.of(planted))).hasSize(4);
        assertThatThrownBy(() -> WorkflowRules.unpinnedActions(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a tag, a branch, a short or upper case commit, a missing or incomplete version and a docker image are named
    @Test
    void theUnpinnedActionsAreNamed(@TempDir Path dir) throws IOException {
        String jobs = """
                jobs:
                  a:
                    steps:
                      - uses: actions/checkout@v5
                      - name: branch
                        uses: actions/setup-java@main
                      - name: short
                        uses: actions/setup-python@ece7cb0 # v6.3.0
                      - name: upper
                        uses: actions/upload-artifact@EA165F8D65B6E75B540449E92B4886F43607FA02 # v4.6.2
                      - name: no comment
                        uses: actions/download-artifact@d3f86a106a0bac45b974a628896c90dbdf5c8093
                      - name: no version
                        uses: gradle/actions/setup-gradle@0723195856401067f7a2779048b490ace7a47d7c # latest
                      - name: major only
                        uses: gradle/actions/wrapper-validation@0723195856401067f7a2779048b490ace7a47d7c # v5
                      - name: image
                        uses: docker://alpine:3
                      - name: pinned
                        uses: actions/checkout@08c6903cd8c0fde910a37f88322edcfb5dd907a8 # v5.0.0
                      - name: pinned with path
                        uses: gradle/actions/setup-gradle@0723195856401067f7a2779048b490ace7a47d7c # v5.0.2
                  b:
                    uses: ./.github/workflows/repository-checks.yml
                """;

        assertThat(unpinned(dir, jobs)).containsExactly("actions/checkout@v5", "actions/setup-java@main",
                "actions/setup-python@ece7cb0 # v6.3.0",
                "actions/upload-artifact@EA165F8D65B6E75B540449E92B4886F43607FA02 # v4.6.2",
                "actions/download-artifact@d3f86a106a0bac45b974a628896c90dbdf5c8093",
                "gradle/actions/setup-gradle@0723195856401067f7a2779048b490ace7a47d7c # latest",
                "gradle/actions/wrapper-validation@0723195856401067f7a2779048b490ace7a47d7c # v5", "docker://alpine:3");
        assertThat(unpinned(dir, "jobs: {}\n")).isEmpty();

        // the blanks around a value: those inside stay, those at the ends go, a value of blanks only is empty and so unpinned;
        // a comment, a longer key and a dash without a blank are no uses line
        String blanks = """
                steps:
                  - uses:\t actions/checkout@v5 \t\s
                    uses:   a  b\r
                  - uses:  \s
                  - uses:
                    # uses: actions/setup-java@v5
                    xuses: a
                    -uses: a
                """;
        assertThat(unpinned(dir, blanks)).containsExactly("actions/checkout@v5", "a  b", "", "");
        assertThat(unpinned(dir, "uses: x@y")).containsExactly("x@y");
        assertThat(unpinned(dir, "uses:")).containsExactly("");
    }

    /** The values that the rule names in a workflow of this text. */
    private static List<String> unpinned(Path dir, String text) throws IOException {
        Path file = Files.writeString(Files.createTempFile(dir, "workflow", ".yml"), text);
        return WorkflowRules.unpinnedActions(List.of(file)).stream()
                .map(problem -> problem.substring(problem.indexOf(": ", file.toString().length()) + 2)).toList();
    }

    // TODO-CASE a checkout that keeps its credentials is found
    @Test
    void checkoutsKeepNoCredentials(@TempDir Path dir) throws IOException {
        Path clean = workflow(dir, "clean.yml", "- uses: actions/checkout@x\n  with:\n    persist-credentials: false\n");
        Path planted = workflow(dir, "planted.yml", "- uses: actions/checkout@x\n");

        assertThat(WorkflowRules.persistedCredentials(List.of(clean))).isEmpty();
        assertThat(WorkflowRules.persistedCredentials(List.of(planted))).hasSize(1);
        assertThatThrownBy(() -> WorkflowRules.persistedCredentials(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE every form of an install of pip needs the hashes
    @Test
    void installsRequireHashes(@TempDir Path dir) throws IOException {
        Path clean = workflow(dir, "clean.yml", """
                run: python -m pip install --require-hashes -r r.txt
                run: |
                  pip install \\
                    --require-hashes -r r.txt
                # pip install x
                run: pip --version
                """);
        Path planted = workflow(dir, "planted.yml", """
                run: pip install x
                run: pip3 install x
                run: python -m pip install x
                run: .venv/bin/pip install x
                run: '& "C:/v/Scripts/pip.exe" install x'
                """);

        assertThat(WorkflowRules.unhashedInstalls(List.of(clean))).isEmpty();
        assertThat(WorkflowRules.unhashedInstalls(List.of(planted))).hasSize(5);
        assertThatThrownBy(() -> WorkflowRules.unhashedInstalls(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE an upload without overwrite in its step is found
    @Test
    void uploadsOverwrite(@TempDir Path dir) throws IOException {
        Path clean = workflow(dir, "clean.yml", """
                steps:
                  - name: keep
                    uses: actions/upload-artifact@x
                    with:
                      overwrite: true
                """);
        Path planted = workflow(dir, "planted.yml", """
                steps:
                  - uses: actions/upload-artifact@x
                    with:
                      name: a
                  - run: echo
                    with:
                      overwrite: true
                """);

        assertThat(WorkflowRules.uploadsWithoutOverwrite(List.of(clean))).isEmpty();
        assertThat(WorkflowRules.uploadsWithoutOverwrite(List.of(planted))).containsExactly(planted + ":2: upload without overwrite: true");
        assertThatThrownBy(() -> WorkflowRules.uploadsWithoutOverwrite(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a job that runs Gradle validates the wrapper once, after the checkout and before Gradle, whatever its name
    @Test
    void jobsValidateTheWrapper(@TempDir Path dir) throws IOException {
        Path clean = workflow(dir, "clean.yml", """
                on: push
                jobs:
                  Build_2:
                    steps:
                      - uses: actions/checkout@x
                      - uses: gradle/actions/wrapper-validation@x
                      - run: ./gradlew check
                  docs:
                    steps:
                      # gradlew is not run here
                      - run: echo
                """);
        Path planted = workflow(dir, "planted.yml", """
                jobs:
                  Build_2:
                    steps:
                      - uses: actions/checkout@x
                      - run: ./gradlew check
                  late:
                    steps:
                      - uses: actions/checkout@x
                      - uses: gradle/actions/setup-gradle@x
                      - uses: gradle/actions/wrapper-validation@x
                  early:
                    steps:
                      - uses: gradle/actions/wrapper-validation@x
                      - uses: actions/checkout@x
                      - run: ./gradlew check
                  twice:
                    steps:
                      - uses: actions/checkout@x
                      - uses: gradle/actions/wrapper-validation@x
                      - uses: gradle/actions/wrapper-validation@x
                      - run: ./gradlew check
                """);

        assertThat(GradleWrapperRules.unvalidatedJobs(List.of(clean))).isEmpty();
        assertThat(GradleWrapperRules.unvalidatedJobs(List.of(planted))).containsExactly(
                planted + ":Build_2: does not validate the wrapper", planted + ":late: validates the wrapper after Gradle",
                planted + ":early: validates the wrapper before the repository is checked out",
                planted + ":twice: validates the wrapper more than once");
        assertThatThrownBy(() -> GradleWrapperRules.unvalidatedJobs(List.of(workflow(dir, "none.yml", "jobs:\n  a:\n    x: 1\n"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GradleWrapperRules.unvalidatedJobs(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE wrapper properties and a wrapper jar that differ from the published values are found
    @Test
    void theWrapperIsThePublishedOne(@TempDir Path dir) throws IOException, NoSuchAlgorithmException {
        Path properties = Files.writeString(dir.resolve("gradle-wrapper.properties"),
                "distributionUrl=https\\://example.org/g.zip\ndistributionSha256Sum=ab\nvalidateDistributionUrl=true\n");
        Path jar = Files.writeString(dir.resolve("gradle-wrapper.jar"), "jar");
        String sum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest("jar".getBytes(StandardCharsets.UTF_8)));

        assertThat(GradleWrapperRules.propertyProblems(properties, "https://example.org/g.zip", "ab")).isEmpty();
        assertThat(GradleWrapperRules.propertyProblems(properties, "https://example.org/other.zip", "cd")).hasSize(2);
        assertThat(GradleWrapperRules.jarProblems(jar, sum)).isEmpty();
        assertThat(GradleWrapperRules.jarProblems(jar, "ab")).hasSize(1);
    }

    // TODO-CASE comment lines of batch and shell scripts are dropped
    @Test
    void commentsOfScriptsAreDropped() {
        assertThat(ScriptRules.withoutComments("# a\n:: b\nREM c\n@rem d\n  rem\necho remark\n:label"))
                .isEqualTo("echo remark\n:label");
    }

    // TODO-CASE a comment is no command line, however a batch file or a shell script writes it
    @Test
    void everyFormOfACommentIsDropped() {
        assertThat(ScriptRules.withoutComments("""
                rem a
                  rem b
                REM c
                @rem d
                :: e
                  # f
                rem
                echo remark
                :label
                """)).isEqualTo("echo remark\n:label");
    }

    // TODO-CASE a function that differs between scripts, or is missing in one, is found
    @Test
    void sharedFunctionsAreAlike(@TempDir Path dir) throws IOException {
        Path one = workflow(dir, "one.sh", "check() {\n  echo one.sh\n}\nother() {\n  echo\n}\n");
        Path two = workflow(dir, "two.sh", "check() {\r\n  echo two.sh\r\n}\r\nother() {\r\n  exit\r\n}\r\n");
        Path batch = workflow(dir, "one.cmd", ":check\necho a\n:end\necho b\n");
        UnaryOperator<String> normalize = text -> text.replaceAll("\\w+\\.sh", "SCRIPT");

        assertThat(ScriptRules.function(batch, "check")).isEqualTo(":check\necho a");
        assertThat(ScriptRules.differingFunctions(List.of("check"), List.of(one, two), normalize)).isEmpty();
        assertThat(ScriptRules.differingFunctions(List.of("other"), List.of(one, two), normalize)).hasSize(1);
        assertThat(ScriptRules.differingFunctions(List.of("gone"), List.of(one, two), normalize)).hasSize(2);
        assertThatThrownBy(() -> ScriptRules.differingFunctions(List.of("check"), List.of(one), normalize))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE lines without a name that differ between two scripts, or are missing in one, are found
    @Test
    void sharedLinesAreAlike(@TempDir Path dir) throws IOException {
        Path one = workflow(dir, "one.cmd", "set \"A_X=1\"\necho a\nif A_X goto :refused\n");
        Path two = workflow(dir, "two.cmd", "set \"B_X=1\"\r\necho b\r\nif B_X goto :refused\r\n");
        Path none = workflow(dir, "none.cmd", "echo a\n");
        Pattern lines = Pattern.compile("^set |goto :refused$");
        UnaryOperator<String> normalize = text -> text.replaceAll("\\b[AB]_", "V_");

        assertThat(ScriptRules.differingLines(one, two, lines, normalize)).isEmpty();
        assertThat(ScriptRules.differingLines(one, one, lines)).isEmpty();
        assertThat(ScriptRules.differingLines(one, two, lines)).singleElement().asString()
                .contains("set \"A_X=1\"\nif A_X goto :refused").contains("set \"B_X=1\"\nif B_X goto :refused");
        // one match over several lines takes all of them
        assertThat(ScriptRules.differingLines(one, two, Pattern.compile("(?s)^set .*?:refused$"), normalize))
                .singleElement().asString().contains("echo a").contains("echo b");
        assertThat(ScriptRules.differingLines(one, none, lines, normalize))
                .containsExactly(none + ": has no line that matches " + lines.pattern());
        assertThat(ScriptRules.differingLines(none, none, lines)).hasSize(2);
    }

    private static Path workflow(Path dir, String name, String text) throws IOException {
        return Files.writeString(dir.resolve(name), text);
    }
}
