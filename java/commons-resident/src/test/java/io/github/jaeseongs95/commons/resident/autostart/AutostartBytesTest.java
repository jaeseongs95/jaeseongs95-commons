// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.process.ProcessAccount;

/** The whole text of what starts a program at sign-in, written out here, so that a changed byte shows. */
@VeridgerKind("UNIT")
class AutostartBytesTest {

    @TempDir
    private Path work;

    private static final List<String> COMMAND = List.of("/usr/bin/java", "-XX:+UseSerialGC", "-Xlog:disable", "-jar", "/home/u/a b/hook.jar");

    // TODO-CASE the systemd user unit is this text, at this path
    @Test
    void theUserUnit() {
        assertThat(AutostartFiles.systemdUnit(
                "Written by example install: starts the resident program of Example at login. Do not edit: the next run replaces this file.",
                "Example: resident program", COMMAND, "start", "stop", Duration.ofSeconds(120))).isEqualTo("""
                # Written by example install: starts the resident program of Example at login. Do not edit: the next run replaces this file.
                [Unit]
                Description=Example: resident program
                [Service]
                Type=oneshot
                RemainAfterExit=yes
                TimeoutStartSec=120
                KillMode=process
                ExecStart="/usr/bin/java" "-XX:+UseSerialGC" "-Xlog:disable" "-jar" "/home/u/a b/hook.jar" start
                ExecStop="/usr/bin/java" "-XX:+UseSerialGC" "-Xlog:disable" "-jar" "/home/u/a b/hook.jar" stop
                [Install]
                WantedBy=default.target
                """);
        assertThat(AutostartFiles.systemdUnitPath(work, "example-resident"))
                .isEqualTo(work.resolve("systemd").resolve("user").resolve("example-resident.service"));
    }

    // TODO-CASE the launchd property list is this text, at this path, with this label
    @Test
    void thePropertyList() {
        assertThat(AutostartFiles.launchdPlist("org.example.resident",
                List.of("/usr/bin/java", "-XX:+UseSerialGC", "-Xlog:disable", "-jar", "/Users/a&b/hook.jar", "start"))).isEqualTo("""
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "https://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <dict>
                  <key>Label</key><string>org.example.resident</string>
                  <key>ProgramArguments</key>
                  <array>
                    <string>/usr/bin/java</string>
                    <string>-XX:+UseSerialGC</string>
                    <string>-Xlog:disable</string>
                    <string>-jar</string>
                    <string>/Users/a&amp;b/hook.jar</string>
                    <string>start</string>
                  </array>
                  <key>RunAtLoad</key><true/>
                  <key>AbandonProcessGroup</key><true/>
                </dict>
                </plist>
                """);
        assertThat(AutostartFiles.launchdPlistPath(work, "org.example.resident"))
                .isEqualTo(work.resolve("Library").resolve("LaunchAgents").resolve("org.example.resident.plist"));
    }

    // TODO-CASE the file of the Windows logon task is these bytes
    @Test
    void theLogonTask() throws IOException, InterruptedException {
        FakeSchedulers.program(work, "schtasks.exe");
        List<byte[]> handedOver = new ArrayList<>();
        UserAutostart autostart = UserAutostart.of(List.of(work), command -> {
            List<String> words = command.command();
            handedOver.add(Files.readAllBytes(Path.of(words.get(words.indexOf("/XML") + 1))));
            return FakeSchedulers.ended(0);
        }, FakeSchedulers.LIMITS);
        Path folder = work.resolve("client");

        autostart.register(new AutostartEntry("Example Resident",
                List.of("C:/Java/bin/javaw.exe", "-jar", "C:/a b/hook.jar", "start"), folder, "Example: resident program", null));

        String xml = """
                <?xml version="1.0" encoding="UTF-16"?>
                <Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
                  <RegistrationInfo>
                    <Description>Example: resident program</Description>
                  </RegistrationInfo>
                  <Triggers>
                    <LogonTrigger>
                      <Enabled>true</Enabled>
                      <UserId>@USER@</UserId>
                    </LogonTrigger>
                  </Triggers>
                  <Principals>
                    <Principal id="Author">
                      <UserId>@USER@</UserId>
                      <LogonType>InteractiveToken</LogonType>
                      <RunLevel>LeastPrivilege</RunLevel>
                    </Principal>
                  </Principals>
                  <Settings>
                    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>
                    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>
                    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>
                    <StartWhenAvailable>true</StartWhenAvailable>
                    <Hidden>true</Hidden>
                    <ExecutionTimeLimit>PT0S</ExecutionTimeLimit>
                  </Settings>
                  <Actions Context="Author">
                    <Exec>
                      <Command>C:/Java/bin/javaw.exe</Command>
                      <Arguments>-jar &quot;C:/a b/hook.jar&quot; start</Arguments>
                      <WorkingDirectory>@FOLDER@</WorkingDirectory>
                    </Exec>
                  </Actions>
                </Task>
                """.replace("@USER@", ProcessAccount.name().orElseThrow()).replace("@FOLDER@", folder.toString());
        assertThat(handedOver).singleElement().satisfies(bytes -> {
            assertThat(Arrays.copyOf(bytes, 2)).containsExactly(0xFF, 0xFE);
            assertThat(Arrays.copyOfRange(bytes, 2, bytes.length)).isEqualTo(xml.getBytes(StandardCharsets.UTF_16LE));
        });
    }
}
