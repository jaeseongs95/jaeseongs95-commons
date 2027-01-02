// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaeseongs95.commons.test.FaultFileSystem;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The task of the Windows Task Scheduler. */
@VeridgerKind("UNIT")
class ScheduledTaskTest {

    @TempDir
    Path root;

    private static ScheduledTask task(@Nullable Duration limit) {
        return new ScheduledTask("acme updater", Duration.ofMinutes(1), limit, "C:\\acme\\lib\\update.cmd", "--name=acme \"--lib=C:\\acme {x}\"", "C:\\acme\\lib");
    }

    // TODO-CASE the file of a task is a byte order mark and these XML lines in UTF-16LE, without a limit PT0S
    @Test
    void theBytesOfTheTask() {
        String xml = """
                <?xml version="1.0" encoding="UTF-16"?>
                <Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
                  <RegistrationInfo>
                    <Description>acme updater</Description>
                  </RegistrationInfo>
                  <Triggers>
                    <TimeTrigger>
                      <Repetition>
                        <Interval>PT1M</Interval>
                        <StopAtDurationEnd>false</StopAtDurationEnd>
                      </Repetition>
                      <StartBoundary>2000-01-01T00:00:00</StartBoundary>
                      <Enabled>true</Enabled>
                    </TimeTrigger>
                  </Triggers>
                  <Principals>
                    <Principal id="Author">
                      <UserId>S-1-5-18</UserId>
                      <RunLevel>HighestAvailable</RunLevel>
                    </Principal>
                  </Principals>
                  <Settings>
                    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>
                    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>
                    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>
                    <AllowHardTerminate>true</AllowHardTerminate>
                    <StartWhenAvailable>true</StartWhenAvailable>
                    <Enabled>true</Enabled>
                    <ExecutionTimeLimit>PT0S</ExecutionTimeLimit>
                  </Settings>
                  <Actions Context="Author">
                    <Exec>
                      <Command>C:\\acme\\lib\\update.cmd</Command>
                      <Arguments>--name=acme &quot;--lib=C:\\acme {x}&quot;</Arguments>
                      <WorkingDirectory>C:\\acme\\lib</WorkingDirectory>
                    </Exec>
                  </Actions>
                </Task>
                """;

        byte[] bytes = task(null).bytes();

        assertThat(Arrays.copyOf(bytes, 2)).containsExactly(0xFF, 0xFE);
        assertThat(Arrays.copyOfRange(bytes, 2, bytes.length)).isEqualTo(xml.getBytes(StandardCharsets.UTF_16LE));
        assertThat(task(Duration.ofHours(2)).xml()).contains("<ExecutionTimeLimit>PT2H</ExecutionTimeLimit>");
        assertThatThrownBy(() -> task(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ScheduledTask("d", Duration.ofSeconds(59), null, "c", "a", "w")).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a task is registered from a file of those bytes that is gone afterwards, also when the registration fails
    @Test
    void theRegistration() throws Exception {
        FakeHost host = FakeHost.windows(root);
        Path folder = Files.createDirectory(root.resolve("lib"));
        List<byte[]> handedOver = new ArrayList<>();
        ServiceCommands commands = host.commands(command -> {
            Path file = Path.of(command.getLast());
            assertThat(file.getFileName().toString()).startsWith(".acme-task-").endsWith(".xml");
            handedOver.add(Files.readAllBytes(file));
            return FakeHost.ok("");
        });

        task(null).register(commands, "AcmeUpdater", folder, ".acme-task-");

        assertThat(handedOver).containsExactly(task(null).bytes());
        assertThat(host.arguments().getFirst().subList(0, 5)).containsExactly("/create", "/f", "/tn", "AcmeUpdater", "/xml");
        assertThat(folder).isEmptyDirectory();
        assertThatThrownBy(() -> task(null).register(host.commands(_ -> FakeHost.failed(5)), "AcmeUpdater", folder, ".acme-task-"))
                .isInstanceOf(ServiceCommandException.class).hasMessage("schtasks.exe /create AcmeUpdater failed (exit 5)");
        assertThat(folder).isEmptyDirectory();
    }

    // TODO-CASE the definition is handed over whole where one write takes only a part
    @Test
    void theDefinitionIsWrittenWhole() throws Exception {
        FakeHost host = FakeHost.windows(root);
        Path folder = Files.createDirectory(root.resolve("lib"));
        List<byte[]> handedOver = new ArrayList<>();
        ServiceCommands commands = host.commands(command -> {
            handedOver.add(Files.readAllBytes(Path.of(command.getLast())));
            return FakeHost.ok("");
        });

        try (FaultFileSystem faults = new FaultFileSystem(FileSystems.getDefault()).shortWrites()) {
            task(null).register(commands, "AcmeUpdater", faults.wrap(folder), ".acme-task-");
        }

        assertThat(handedOver).containsExactly(task(null).bytes());
    }

    // TODO-CASE a task is removed with schtasks delete, and a name that is an option is refused
    @Test
    void theRemoval() throws Exception {
        FakeHost host = FakeHost.windows(root);

        ScheduledTask.delete(host.commands(_ -> FakeHost.ok("")), "AcmeUpdater");

        assertThat(host.arguments()).containsExactly(List.of("/delete", "/f", "/tn", "AcmeUpdater"));
        assertThatThrownBy(() -> ScheduledTask.delete(host.commands(_ -> FakeHost.failed(1)), "AcmeUpdater"))
                .isInstanceOf(IOException.class).hasMessage("schtasks.exe /delete AcmeUpdater failed (exit 1)");
        assertThatThrownBy(() -> ScheduledTask.delete(host.commands(_ -> FakeHost.ok("")), "/all")).isInstanceOf(IllegalArgumentException.class);
    }
}
