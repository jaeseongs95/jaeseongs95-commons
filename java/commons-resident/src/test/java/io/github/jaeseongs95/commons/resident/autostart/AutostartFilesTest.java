// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class AutostartFilesTest {

    private static final String LABEL = "org.example.resident";
    private static final Duration LIMIT = Duration.ofSeconds(90);

    @TempDir
    private Path temp;

    // TODO-CASE neither a unit nor a property list is written with a control character or half a character
    @Test
    void refusesCharactersThatBreakTheFile() {
        for (String jar : List.of("/opt/a\nb.jar", "/opt/a\u0001b.jar", "/opt/a\u007Fb.jar", "/opt/a\uD800b.jar", "/opt/a\uFFFEb.jar")) {
            List<String> command = List.of("/usr/bin/java", "-jar", jar);
            assertThatThrownBy(() -> AutostartFiles.systemdUnit("header", "description", command, "start", "stop", LIMIT))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("a value of a service file");
            assertThatThrownBy(() -> AutostartFiles.launchdPlist(LABEL, command))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("a value of a service file");
        }
    }

    // TODO-CASE the words of a unit are escaped for systemd in both lines
    @Test
    void escapesTheWordsOfAUnit() {
        String unit = AutostartFiles.systemdUnit("header", "100% resident",
                List.of("/opt/100%$java/bin/java", "-jar", "/home/alice/my dir/hook.jar"), "start", "stop", LIMIT);

        assertThat(unit)
                .contains("Description=100%% resident\n")
                .contains("TimeoutStartSec=90\n")
                .contains("ExecStart=\"/opt/100%%$$java/bin/java\" \"-jar\" \"/home/alice/my dir/hook.jar\" start\n")
                .contains("ExecStop=\"/opt/100%%$$java/bin/java\" \"-jar\" \"/home/alice/my dir/hook.jar\" stop\n");
    }

    // TODO-CASE a unit whose lines or start and stop arguments could add lines or commands is refused
    @Test
    void refusesWhatWouldChangeTheShapeOfAUnit() {
        List<String> command = List.of("/usr/bin/java");
        for (String line : List.of("a\nExecStart=/bin/false", "a\\")) {
            assertThatThrownBy(() -> AutostartFiles.systemdUnit(line, "d", command, "start", "stop", LIMIT)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> AutostartFiles.systemdUnit("h", line, command, "start", "stop", LIMIT)).isInstanceOf(IllegalArgumentException.class);
        }
        for (String argument : List.of("", "a b", ";", "$HOME", "%h", "\"")) {
            assertThatThrownBy(() -> AutostartFiles.systemdUnit("h", "d", command, argument, "stop", LIMIT)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> AutostartFiles.systemdUnit("h", "d", command, "start", argument, LIMIT)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> AutostartFiles.systemdUnit("h", "d", List.of(), "start", "stop", LIMIT)).isInstanceOf(IllegalArgumentException.class);
        for (Duration time : List.of(Duration.ZERO, Duration.ofSeconds(-1), Duration.ofMillis(1500))) {
            assertThatThrownBy(() -> AutostartFiles.systemdUnit("h", "d", command, "start", "stop", time)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    // TODO-CASE the words of a property list are escaped as XML text
    @Test
    void escapesTheWordsOfAPropertyList() {
        assertThat(AutostartFiles.launchdPlist(LABEL, List.of("/opt/a&b/java", "-jar", "/Users/alice/<hook>/hook.jar", "start")))
                .contains("<key>Label</key><string>" + LABEL + "</string>")
                .contains("<string>/opt/a&amp;b/java</string>")
                .contains("<string>/Users/alice/&lt;hook&gt;/hook.jar</string>")
                .contains("<string>start</string>");
    }

    // TODO-CASE a definition file is written with its folders and removed without making one
    @Test
    void writesAndDeletesFiles() throws IOException {
        Path file = temp.toRealPath().resolve("config").resolve("unit.service");

        AutostartFiles.write(file, "[Service]\n");

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("[Service]\n");
        AutostartFiles.delete(file);
        assertThat(file).doesNotExist();
        Path missing = temp.toRealPath().resolve("never-created");
        AutostartFiles.delete(missing.resolve("unit.service"));
        assertThat(missing).doesNotExist();
    }

    // TODO-CASE the javaw.exe beside the Java program is taken for a logon task, and the program itself without one
    @Test
    void prefersTheWindowlessLauncher() throws IOException {
        Path bin = Files.createDirectories(temp.resolve("jdk").resolve("bin"));
        Path java = Files.writeString(bin.resolve("java.exe"), "java");
        assertThat(AutostartFiles.windowlessLauncher(java)).isEqualTo(java);

        Path javaw = Files.writeString(bin.resolve("javaw.exe"), "javaw");
        assertThat(AutostartFiles.windowlessLauncher(java)).isEqualTo(javaw);
    }
}
