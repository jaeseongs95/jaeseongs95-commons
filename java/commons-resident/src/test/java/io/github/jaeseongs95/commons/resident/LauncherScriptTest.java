// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class LauncherScriptTest {

    private static final String MARKER = "Written by example install";
    private static final int MAX = 64 * 1024;

    @TempDir
    private Path temp;

    private static LauncherScript posix(String description, String java, String jar) {
        return new LauncherScript(LauncherScript.Kind.POSIX, MARKER, List.of("Written by deploy/install.sh"), description, java, jar);
    }

    private static LauncherScript cmd(String description, String java, String jar) {
        return new LauncherScript(LauncherScript.Kind.WINDOWS_CMD, MARKER, List.of("Written by deploy\\install.cmd"), description, java, jar);
    }

    // TODO-CASE the POSIX script is this text
    @Test
    void thePosixText() {
        assertThat(posix("runs example.jar of the installation 1.0.0.", "/opt/jdk/bin/java", "/home/u/a b/example.jar").text()).isEqualTo("""
                #!/bin/sh
                # Written by example install: runs example.jar of the installation 1.0.0.
                exec /opt/jdk/bin/java -jar '/home/u/a b/example.jar' "$@"
                """);
    }

    // TODO-CASE the POSIX script quotes spaces, apostrophes and dollar signs for the shell
    @Test
    void quotesForThePosixShell() {
        assertThat(posix("d", "/opt/my java/bin/java", "/home/alice/it's$dir/example.jar").text())
                .endsWith("exec '/opt/my java/bin/java' -jar '/home/alice/it'\\''s$dir/example.jar' \"$@\"\n");
    }

    // TODO-CASE the cmd script doubles percent signs and ends its lines with CR and LF
    @Test
    void theCmdText() {
        assertThat(cmd("runs it.", "C:\\Program Files\\Java 100%\\bin\\java.exe", "C:\\Users\\a%b\\example.jar").text()).isEqualTo("""
                @echo off
                rem Written by example install: runs it.
                "C:\\Program Files\\Java 100%%\\bin\\java.exe" -jar "C:\\Users\\a%%b\\example.jar" %*
                exit /b %ERRORLEVEL%
                """.replace("\n", "\r\n"));
    }

    // TODO-CASE a cmd script with a path outside ASCII runs in UTF-8, puts the code page back and keeps the exit code
    @Test
    void aCmdPathOutsideAsciiSelectsUtf8() throws IOException {
        LauncherScript script = cmd("runs it.", "C:\\Java\\bin\\java.exe", "C:\\Users\\한글\\example.jar");

        assertThat(script.text()).isEqualTo("""
                @echo off
                rem Written by example install: runs it.
                setlocal
                for /f "tokens=2 delims=:." %%p in ('chcp') do set "LAUNCHER_CODE_PAGE=%%p"
                chcp 65001 >nul
                "C:\\Java\\bin\\java.exe" -jar "C:\\Users\\한글\\example.jar" %*
                set "LAUNCHER_EXIT_CODE=%ERRORLEVEL%"
                chcp %LAUNCHER_CODE_PAGE% >nul
                exit /b %LAUNCHER_EXIT_CODE%
                """.replace("\n", "\r\n"));
        Path folder = temp.toRealPath().resolve("bin");
        assertThatThrownBy(() -> script.write(folder, "example.cmd", StandardCharsets.UTF_16LE, MAX))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("UTF-8");
        assertThat(folder).doesNotExist();
    }

    // TODO-CASE a double quote in a cmd path, a line break in any part and a blank marker are refused
    @Test
    void rejectsUnsafeParts() {
        assertThatThrownBy(() -> cmd("d", "C:\\bad\"path\\java.exe", "a.jar").text())
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("double quotes");
        assertThatThrownBy(() -> cmd("d", "java\necho pwn", "a.jar").text()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> posix("1\n.0", "/usr/bin/java", "a.jar")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LauncherScript(LauncherScript.Kind.POSIX, " ", List.of(), "d", "java", "a.jar"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LauncherScript(LauncherScript.Kind.POSIX, MARKER, List.of(""), "d", "java", "a.jar"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a file of the user is kept as a backup, and a script of the writer or of an earlier one is replaced without one
    @Test
    void keepsAFileOfTheUserAndReplacesItsOwn() throws IOException {
        Path folder = Files.createDirectories(temp.toRealPath().resolve("bin"));
        Path script = Files.writeString(folder.resolve("example"), "#!/bin/sh\necho custom\n");

        LauncherScript.Written first = posix("1.0.0", "/usr/bin/java", "/opt/example.jar")
                .write(folder, "example", StandardCharsets.UTF_8, MAX);
        LauncherScript.Written second = posix("1.1.0", "/usr/bin/java", "/opt/v2/example.jar")
                .write(folder, "example", StandardCharsets.UTF_8, MAX);

        assertThat(first.backup()).contains(folder.resolve("example.backup"));
        assertThat(Files.readString(folder.resolve("example.backup"))).isEqualTo("#!/bin/sh\necho custom\n");
        assertThat(second.backup()).isEmpty();
        assertThat(Files.readString(script)).contains("1.1.0");

        Path cmdScript = Files.writeString(folder.resolve("example.cmd"), "@echo off\r\nrem Written by deploy\\install.cmd: old\r\n");
        assertThat(cmd("1.1.0", "C:\\Java\\java.exe", "C:\\cli\\example.jar").write(folder, "example.cmd", StandardCharsets.UTF_8, MAX).backup())
                .isEmpty();
        assertThat(folder.resolve("example.cmd.backup")).doesNotExist();
        assertThat(Files.readString(cmdScript)).contains("1.1.0");
    }

    // TODO-CASE a second file of the user does not overwrite the backup of the first
    @Test
    void doesNotOverwriteAnEarlierBackup() throws IOException {
        Path folder = temp.toRealPath();
        LauncherScript script = posix("d", "/usr/bin/java", "/opt/example.jar");
        for (String own : List.of("first", "second", "third")) {
            Files.writeString(folder.resolve("example"), own);
            script.write(folder, "example", StandardCharsets.UTF_8, MAX);
        }

        assertThat(folder.resolve("example.backup")).hasContent("first");
        assertThat(folder.resolve("example.backup.1")).hasContent("second");
        assertThat(folder.resolve("example.backup.2")).hasContent("third");
    }

    // TODO-CASE a path the charset cannot write fails the write and changes nothing
    @Test
    void failsOnACharacterTheCharsetCannotWrite() throws IOException {
        Path folder = temp.toRealPath().resolve("bin");

        assertThatThrownBy(() -> posix("d", "/usr/bin/java", "/home/é/example.jar").write(folder, "example", StandardCharsets.US_ASCII, MAX))
                .isInstanceOf(IOException.class).hasMessageContaining("US-ASCII");
        assertThat(folder).doesNotExist();

        Files.createDirectory(folder);
        Path own = Files.writeString(folder.resolve("example"), "mine");
        assertThatThrownBy(() -> posix("d", "/usr/bin/java", "/home/é/example.jar").write(folder, "example", StandardCharsets.US_ASCII, MAX))
                .isInstanceOf(IOException.class);
        assertThat(own).hasContent("mine");
        assertThat(folder.resolve("example.backup")).doesNotExist();
    }

    // TODO-CASE a file larger than the caller reads is refused and kept
    @Test
    void refusesAFileLargerThanTheLimit() throws IOException {
        Path folder = temp.toRealPath();
        Path own = Files.writeString(folder.resolve("example"), "0123456789");

        assertThatThrownBy(() -> posix("d", "java", "a.jar").write(folder, "example", StandardCharsets.UTF_8, 9))
                .isInstanceOf(IOException.class).hasMessageContaining("larger than 9 bytes");
        assertThat(own).hasContent("0123456789");
    }

    // TODO-CASE a POSIX script can be run once it is written
    @Test
    void thePosixScriptIsExecutable() throws IOException {
        Path folder = temp.toRealPath();

        Path script = posix("d", "java", "a.jar").write(folder, "example", StandardCharsets.UTF_8, MAX).path();

        assertThat(Files.isExecutable(script)).isTrue();
    }
}
