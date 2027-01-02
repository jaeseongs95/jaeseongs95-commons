// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** How a template and fragments become one script, and what is refused. What the fragments do is asked by running them. */
@VeridgerKind("UNIT")
class AssembleScriptTaskTest {
    /** As in the other tests that build a project: the caches of ProjectBuilder stay out of the temporary folder of the test. */
    private static final Path GRADLE_USER_HOME = Path.of(System.getProperty("commons.test.projectBuilderUserHome", "build/tmp/project-builder-home")).toAbsolutePath();

    private static final Map<String, String> CMD_VALUES = Map.of("SIGNER", "test-release", "P", "T", "SCRIPT", "test.cmd");

    // TODO-CASE an include line of an sh template is replaced by its fragment with LF line ends and the signer filled in
    @Test
    void anShScriptTakesTheShFragmentsWithLfLineEnds() {
        String script = AssembleScriptTask.assembled("#!/bin/sh\r\n# @include release-names\r\n# @include release-verify\r\nend\r\n", false,
                List.of("release-names", "release-verify"), Map.of("SIGNER", "test-release"));

        assertTrue(script.startsWith("#!/bin/sh\n# SPDX-License-Identifier: Apache-2.0\n"), script);
        assertTrue(script.endsWith("\n  RESOLVED_TAG=$tag\n}\nend\n"), script);
        assertTrue(script.contains("-I test-release -n test-release "), script);
        assertFalse(script.contains("\r"), script);
        assertFalse(script.contains("@@"), script);
        assertFalse(script.contains("@include"), script);
    }

    // TODO-CASE a cmd script takes the cmd fragments with CRLF line ends and the prefix, script name and signer filled in
    @Test
    void aCmdScriptTakesTheCmdFragmentsWithCrlfLineEnds() {
        String script = AssembleScriptTask.assembled("@echo off\nrem @include release-names\nrem @include release-verify\nrem @include plain-path\n", true,
                List.of("release-names", "release-verify", "plain-path"), CMD_VALUES);

        assertTrue(script.startsWith("@echo off\r\nrem SPDX-License-Identifier: Apache-2.0\r\n"), script);
        assertTrue(script.contains("set \"T_RESOLVED_TAG=%T_CHK%\""), script);
        assertTrue(script.contains("echo test.cmd: SHA256SUMS is missing"), script);
        assertFalse(script.replace("\r\n", "").contains("\n"), "a line without a carriage return");
        assertFalse(script.contains("@@"), script);
    }

    static Stream<Arguments> refused() {
        Map<String, String> none = Map.of();
        Map<String, String> signer = Map.of("SIGNER", "test-release");
        return Stream.of(
                Arguments.of("# no include line\n", List.of("plain-path"), none, "no include line for the fragments [plain-path]"),
                Arguments.of("# @include plain-path\n", List.of(), none, "which is not among the fragments"),
                Arguments.of("# @include plain-path\n# @include plain-path\n", List.of("plain-path"), none, "includes plain-path twice"),
                Arguments.of("# @include plain-path\n", List.of("plain-path", "plain-path"), none, "is listed twice"),
                Arguments.of("# @include missing\n", List.of("missing"), none, "there is no sh fragment missing"),
                Arguments.of("# @include up\n", List.of("../cmd/plain-path"), none, "there is no sh fragment ../cmd/plain-path"),
                Arguments.of("# @include release-verify\n", List.of("release-verify"), signer, "needs the fragment release-names"),
                Arguments.of("# @include release-names\n# @include release-verify\n", List.of("release-names", "release-verify"), none, "need a value for [SIGNER]"),
                Arguments.of("# @include plain-path\n", List.of("plain-path"), signer, "no fragment uses the values [SIGNER]"),
                Arguments.of("# @include release-names\n# @include release-verify\n", List.of("release-names", "release-verify"), Map.of("SIGNER", "a b"), "the value of SIGNER"),
                Arguments.of("# @include release-names\n# @include release-verify\n", List.of("release-names", "release-verify"), Map.of("SIGNER", "a$(id)"),
                        "the value of SIGNER"));
    }

    // TODO-CASE a missing include line, an unused or unknown fragment and a missing, unused or unsafe value fail the assembly
    @ParameterizedTest
    @MethodSource("refused")
    void whatWouldWriteAnIncompleteScriptIsRefused(String template, List<String> fragments, Map<String, String> values, String reason) {
        GradleException refusal = assertThrows(GradleException.class, () -> AssembleScriptTask.assembled(template, false, fragments, values));

        assertTrue(refusal.getMessage().contains(reason), refusal.getMessage());
    }

    // TODO-CASE the cmd fragment of the private folder is refused without the path check that it calls
    @Test
    void theFolderOfACmdScriptNeedsThePathCheck() {
        GradleException refusal = assertThrows(GradleException.class,
                () -> AssembleScriptTask.assembled("rem @include private-stage\n", true, List.of("private-stage"), Map.of()));

        assertTrue(refusal.getMessage().contains("private-stage needs the fragment plain-path"), refusal.getMessage());
    }

    // TODO-CASE the task writes the script of the shell that the name of its output states and assembleScripts runs it
    @Test
    void theTaskWritesTheScriptAndAssembleScriptsRunsIt(@TempDir Path folder) throws IOException {
        Project project = ProjectBuilder.builder().withProjectDir(folder.toFile()).withGradleUserHomeDir(GRADLE_USER_HOME.toFile()).build();
        project.getPluginManager().apply(ScriptAssemblyPlugin.class);
        Files.writeString(folder.resolve("template"), "@echo off\nrem @include plain-path\n");
        AssembleScriptTask task = project.getTasks().register("assembleInstall", AssembleScriptTask.class).get();
        task.getTemplate().set(folder.resolve("template").toFile());
        task.getFragments().set(List.of("plain-path"));
        task.getValues().set(Map.of("P", "T", "SCRIPT", "install.cmd"));
        task.getOutput().set(folder.resolve("install.cmd").toFile());

        task.assemble();

        assertEquals(AssembleScriptTask.assembled("@echo off\nrem @include plain-path\n", true, List.of("plain-path"), Map.of("P", "T", "SCRIPT", "install.cmd")),
                Files.readString(folder.resolve("install.cmd")));
        var assembleScripts = project.getTasks().getByName(ScriptAssemblyPlugin.TASK);
        assertTrue(assembleScripts.getTaskDependencies().getDependencies(assembleScripts).contains(task));
    }
}
