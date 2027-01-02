// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.process.ToolProcess;
import io.github.jaeseongs95.commons.process.ToolRunner;

@VeridgerKind("UNIT")
class UserAutostartTest {

    @TempDir
    private Path temp;

    private static UserAutostart over(Path folder, ToolRunner tools) {
        return UserAutostart.of(List.of(folder), tools, FakeSchedulers.LIMITS);
    }

    // TODO-CASE the Windows task is registered for this user from a file that is gone afterwards, then asked for and removed by name
    @Test
    void schtasksArguments() throws IOException, InterruptedException {
        String schtasks = FakeSchedulers.program(temp, "schtasks.exe").toString();
        List<List<String>> recorded = new ArrayList<>();
        List<Path> definitions = new ArrayList<>();
        List<String> tasks = new ArrayList<>();
        UserAutostart autostart = over(temp, command -> {
            List<String> words = command.command();
            int definition = words.indexOf("/XML") + 1;
            if (definition > 0) {
                definitions.add(Path.of(words.get(definition)));
                tasks.add(Files.readString(definitions.getLast(), StandardCharsets.UTF_16));
                recorded.add(words.subList(0, definition));
            } else {
                recorded.add(words);
            }
            return FakeSchedulers.ended(0);
        });

        assertThat(autostart.kind()).isEqualTo(SchedulerKind.SCHTASKS);
        autostart.register(new AutostartEntry("Example Hook", List.of("C:\\Program Files\\Java\\bin\\java.exe", "-jar", "C:\\Program Files\\hook.jar"),
                Path.of("C:\\Program Files\\Example"), "Example hook", null));
        assertThat(autostart.isRegistered("Example Hook")).isTrue();
        autostart.remove("Example Hook");

        assertThat(recorded).containsExactly(
                List.of(schtasks, "/Create", "/F", "/TN", "Example Hook", "/XML"),
                List.of(schtasks, "/Query", "/TN", "Example Hook"),
                List.of(schtasks, "/Delete", "/F", "/TN", "Example Hook"));
        String user = "<UserId>" + ProcessAccount.name().orElseThrow() + "</UserId>";
        assertThat(tasks).singleElement().extracting(task -> task.replaceAll(">\\s+<", "><")).asString()
                .contains("<LogonTrigger><Enabled>true</Enabled>" + user + "</LogonTrigger>")
                .contains(user + "<LogonType>InteractiveToken</LogonType><RunLevel>LeastPrivilege</RunLevel>")
                .contains("<Command>C:\\Program Files\\Java\\bin\\java.exe</Command>")
                .contains("<Arguments>-jar &quot;C:\\Program Files\\hook.jar&quot;</Arguments>")
                .contains("<Hidden>true</Hidden><ExecutionTimeLimit>PT0S</ExecutionTimeLimit>");
        assertThat(definitions).singleElement().satisfies(file -> assertThat(file.getParent()).doesNotExist());
    }

    // TODO-CASE a task of a program without arguments has an empty argument text
    @Test
    void aTaskWithoutArguments() throws IOException {
        String task = AutostartFiles.windowsTask(new AutostartEntry("Example", List.of("C:/hook.exe"), temp, "Example", null), "user");

        assertThat(task).contains("<Arguments></Arguments>");
    }

    // TODO-CASE systemctl gets the reload, enable, query and disable of the user unit, and the run is limited as told
    @Test
    void systemdUserArguments() throws IOException, InterruptedException {
        String systemctl = FakeSchedulers.program(temp, "systemctl").toString();
        List<ToolProcess.Command> recorded = new ArrayList<>();
        UserAutostart autostart = over(temp, command -> {
            recorded.add(command);
            return FakeSchedulers.ended(command.command().contains("is-enabled") ? 1 : 0);
        });

        assertThat(autostart.kind()).isEqualTo(SchedulerKind.SYSTEMD_USER);
        autostart.register(new AutostartEntry("example-hook", List.of("/usr/bin/java"), temp, "Example hook", null));
        assertThat(autostart.isRegistered("example-hook")).isFalse();
        autostart.remove("example-hook");

        assertThat(recorded).extracting(ToolProcess.Command::command).containsExactly(
                List.of(systemctl, "--user", "daemon-reload"),
                List.of(systemctl, "--user", "enable", "--now", "example-hook.service"),
                List.of(systemctl, "--user", "is-enabled", "example-hook.service"),
                List.of(systemctl, "--user", "disable", "--now", "example-hook.service"));
        assertThat(recorded).allSatisfy(command -> {
            assertThat(command.timeout()).isEqualTo(FakeSchedulers.LIMITS.timeout());
            assertThat(command.stdin()).isEqualTo(ToolProcess.Stdin.none());
            assertThat(command.stdout()).isEqualTo(ToolProcess.Capture.bytes(64 * 1024, ToolProcess.Overflow.KEEP_HEAD));
            assertThat(command.stderr()).isEqualTo(ToolProcess.Capture.mergedIntoStdout());
        });
    }

    // TODO-CASE launchctl needs an absolute definition file and gets load, list and remove
    @Test
    void launchdArguments() throws IOException, InterruptedException {
        String launchctl = FakeSchedulers.program(temp, "launchctl").toString();
        Path plist = temp.resolve("org.example.hook.plist");
        List<List<String>> recorded = new ArrayList<>();
        UserAutostart autostart = over(temp, command -> {
            recorded.add(command.command());
            return FakeSchedulers.ended(0);
        });

        assertThat(autostart.kind()).isEqualTo(SchedulerKind.LAUNCHD);
        for (Path refused : new Path[] {null, Path.of("-w")}) {
            AutostartEntry entry = new AutostartEntry("org.example.hook", List.of("/usr/bin/java"), temp, "Example hook", refused);
            assertThatThrownBy(() -> autostart.register(entry)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("launchd registration requires an absolute definitionFile");
        }
        assertThat(recorded).isEmpty();

        autostart.register(new AutostartEntry("org.example.hook", List.of("/usr/bin/java"), temp, "Example hook", plist));
        assertThat(autostart.isRegistered("org.example.hook")).isTrue();
        autostart.remove("org.example.hook");

        assertThat(recorded).containsExactly(
                List.of(launchctl, "load", "-w", plist.toString()),
                List.of(launchctl, "list", "org.example.hook"),
                List.of(launchctl, "remove", "org.example.hook"));
    }

    // TODO-CASE without a scheduler nothing is registered and registering and removing are refused
    @Test
    void noScheduler() throws IOException, InterruptedException {
        UserAutostart missing = over(temp, command -> {
            throw new AssertionError("nothing is run: " + command.command());
        });

        assertThat(missing.kind()).isEqualTo(SchedulerKind.NONE);
        assertThat(missing.isRegistered("example")).isFalse();
        AutostartEntry entry = new AutostartEntry("example", List.of("java"), temp, "desc", null);
        assertThatThrownBy(() -> missing.register(entry)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> missing.remove("example")).isInstanceOf(UnsupportedOperationException.class);
    }

    // TODO-CASE a refusal of the scheduler is told with its output, a cut output says so, and a timeout is told as one
    @Test
    void failuresAndTimeouts() {
        FakeSchedulers.program(temp, "systemctl");
        AutostartEntry entry = new AutostartEntry("example", List.of("java"), temp, "desc", null);

        assertThatThrownBy(() -> over(temp, _ -> FakeSchedulers.ended(2, "permission denied\n", false)).register(entry))
                .isInstanceOf(IOException.class).hasMessage("autostart daemon-reload failed with exit code 2: permission denied");
        assertThatThrownBy(() -> over(temp, _ -> FakeSchedulers.ended(2, "permission", true)).remove("example"))
                .isInstanceOf(IOException.class).hasMessage("autostart remove failed with exit code 2: permission [output cut after 10 bytes]");
        assertThatThrownBy(() -> over(temp, _ -> FakeSchedulers.timedOut()).register(entry))
                .isInstanceOf(IOException.class).hasMessageContaining("timed out");
        assertThatThrownBy(() -> over(temp, _ -> FakeSchedulers.timedOut()).isRegistered("example"))
                .isInstanceOf(IOException.class).hasMessageContaining("timed out");
    }

    // TODO-CASE a name that could be read as an option or lead out of its folder is refused
    @ParameterizedTest
    @ValueSource(strings = {"", " ", "-flag", "--help", "a/b", "a\\b", " a", "../x",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void rejectsUnsafeNames(String name) {
        assertThatThrownBy(() -> AutostartEntry.requireName(name)).isInstanceOf(IllegalArgumentException.class);
    }
}
