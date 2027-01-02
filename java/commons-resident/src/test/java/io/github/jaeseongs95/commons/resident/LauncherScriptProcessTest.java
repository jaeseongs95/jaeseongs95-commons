// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.process.ToolProcess;

/** The batch file, run by {@code cmd.exe} itself. */
@VeridgerKind("CLI")
@EnabledOnOs(value = OS.WINDOWS, disabledReason = "only Windows has cmd.exe")
class LauncherScriptProcessTest {

    private static final Duration LONG = Duration.ofSeconds(60);

    @TempDir
    private Path temp;

    // TODO-CASE the cmd script finds a jar below a folder outside ASCII whatever the code page of the console is, and leaves the code page and the exit code
    @ParameterizedTest
    @ValueSource(ints = {437, 949, 65001})
    void runsAJarBelowAFolderOutsideAscii(int codePage) throws Exception {
        Path folder = Files.createDirectories(temp.toRealPath().resolve("한글 폴더"));
        Path jar = jar(folder.resolve("example.jar"));
        Path script = new LauncherScript(LauncherScript.Kind.WINDOWS_CMD, "Written by a test", List.of(), "d",
                ProcessHandle.current().info().command().orElseThrow(), jar.toString())
                .write(temp.toRealPath().resolve("bin"), "example.cmd", StandardCharsets.UTF_8, 1024).path();
        Path caller = Files.writeString(temp.resolve("caller.cmd"), """
                @echo off
                chcp %d >nul
                call "%%~dp0bin\\%s" one "two words"
                echo code %%ERRORLEVEL%%
                chcp
                """.formatted(codePage, script.getFileName()).replace("\n", "\r\n"));

        ToolProcess.Capture output = ToolProcess.Capture.bytes(4096, ToolProcess.Overflow.KEEP_HEAD);
        ToolProcess.Result result = ToolProcess.run(ToolProcess.Command.of(List.of("cmd.exe", "/d", "/c", caller.toString()), LONG, LONG, LONG)
                .withOutput(output, output));

        assertThat(new String(result.stdout().bytes(), StandardCharsets.ISO_8859_1).lines().map(String::strip))
                .as("error output: %s", new String(result.stderr().bytes(), StandardCharsets.ISO_8859_1))
                .hasSize(3)
                .startsWith("one|two words", "code 7")
                .last().asString().matches(".*\\b" + codePage + "\\b.*");
    }

    private static Path jar(Path file) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, TellsItsArguments.class.getName());
        String entry = TellsItsArguments.class.getName().replace('.', '/') + ".class";
        try (OutputStream out = Files.newOutputStream(file); JarOutputStream jar = new JarOutputStream(out, manifest);
                var program = LauncherScriptProcessTest.class.getClassLoader().getResourceAsStream(entry)) {
            jar.putNextEntry(new JarEntry(entry));
            java.util.Objects.requireNonNull(program).transferTo(jar);
            jar.closeEntry();
        }
        return file;
    }

    /** Tells its arguments and ends with 7. */
    static final class TellsItsArguments {
        static void main(String[] args) {
            System.out.println(String.join("|", args));
            System.exit(7);
        }
    }
}
