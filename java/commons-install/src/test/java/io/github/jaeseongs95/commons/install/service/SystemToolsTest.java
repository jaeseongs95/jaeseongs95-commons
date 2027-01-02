// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** Where the tools of the system are looked for. */
@VeridgerKind("UNIT")
class SystemToolsTest {

    @TempDir
    Path root;

    private static Path program(Path folder, String name) throws IOException {
        Path file = Files.writeString(Files.createDirectories(folder).resolve(name), name);
        assertThat(file.toFile().setExecutable(true)).isTrue();
        return file;
    }

    // TODO-CASE a tool is the first of the fixed folders that has it, and a missing one is named
    @Test
    void theFirstFixedFolderWins() throws IOException {
        Path first = root.resolve("first");
        Path second = root.resolve("second");
        program(second, "tool");
        SystemTools tools = new SystemTools(List.of(first, second), Optional.empty());

        assertThat(tools.require("tool")).isEqualTo(second.resolve("tool"));
        Path nearer = program(first, "tool");
        assertThat(tools.require("tool")).isEqualTo(nearer);
        assertThatThrownBy(() -> tools.require("missing")).isInstanceOf(IOException.class).hasMessage("Required system tool not found: missing");
        assertThatThrownBy(() -> tools.require("../tool")).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE where the host has a Windows system folder no other folder is looked into
    @Test
    void theWindowsFolderIsTheOnlyOne() throws IOException {
        Path linux = root.resolve("bin");
        program(linux, "sc.exe");
        Path system32 = Files.createDirectories(root.resolve("Windows").resolve("System32"));
        SystemTools tools = new SystemTools(List.of(linux), Optional.of(system32));

        assertThatThrownBy(() -> tools.require("sc.exe")).isInstanceOf(IOException.class)
                .hasMessage("Required system tool not found: " + system32.resolve("sc.exe"));
        Files.writeString(system32.resolve("sc.exe"), "sc");
        assertThat(tools.require("sc.exe")).isEqualTo(system32.resolve("sc.exe"));
        assertThat(SystemTools.ofHost(Map.of("SystemRoot", root.resolve("Windows").toString())).windowsSystemFolder()).contains(system32);
        assertThat(SystemTools.ofHost(Map.of()).windowsSystemFolder()).isEmpty();
    }
}
