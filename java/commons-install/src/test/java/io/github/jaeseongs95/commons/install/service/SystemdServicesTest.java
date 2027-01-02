// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaeseongs95.commons.process.ToolProcess;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The services of systemd. */
@VeridgerKind("UNIT")
class SystemdServicesTest {

    private static final List<String> BOTH = List.of("acme", "acme-admin");

    @TempDir
    Path root;

    // TODO-CASE ActiveState, SubState and NRestarts of systemctl show are told as their phase, a reloading unit as active
    @Test
    void theStatusIsParsed() {
        assertThat(SystemdServices.parse("ActiveState=active\nSubState=running\nNRestarts=2\n"))
                .isEqualTo(new ServiceManager.State(ServiceManager.Phase.ACTIVE, "active", "running", 2));
        record Expected(String active, String sub, ServiceManager.Phase phase) {
        }
        for (Expected expected : List.of(
                new Expected("reloading", "reload", ServiceManager.Phase.ACTIVE),
                new Expected("refreshing", "refresh", ServiceManager.Phase.ACTIVE),
                new Expected("activating", "start", ServiceManager.Phase.ACTIVATING),
                new Expected("activating", "auto-restart", ServiceManager.Phase.AUTO_RESTART),
                new Expected("deactivating", "stop", ServiceManager.Phase.DEACTIVATING),
                new Expected("failed", "failed", ServiceManager.Phase.FAILED),
                new Expected("inactive", "dead", ServiceManager.Phase.INACTIVE),
                new Expected("maintenance", "x", ServiceManager.Phase.UNKNOWN))) {
            assertThat(SystemdServices.parse("ActiveState=" + expected.active() + "\nSubState=" + expected.sub() + "\nNRestarts=x\n"))
                    .isEqualTo(new ServiceManager.State(expected.phase(), expected.active(), expected.sub(), 0));
        }
    }

    // TODO-CASE the state is asked with one systemctl show within the query limit, and a failed question is a failure
    @Test
    void theStateIsAsked() throws Exception {
        FakeHost host = FakeHost.linux(root, "systemctl");

        new SystemdServices(host.commands(_ -> FakeHost.ok("ActiveState=active\n")), root).state("acme");

        assertThat(host.arguments()).containsExactly(List.of("show", "-p", "ActiveState", "-p", "SubState", "-p", "NRestarts", "acme"));
        assertThat(host.ran.getFirst().timeout()).isEqualTo(FakeHost.QUERY);
        assertThatThrownBy(() -> new SystemdServices(host.commands(_ -> FakeHost.timedOut()), root).state("acme"))
                .isInstanceOf(ServiceCommandException.class).hasMessage("systemctl show acme timed out");
    }

    // TODO-CASE the units are stopped side by side, an absent one is passed over and any other failure is told
    @Test
    void theUnitsStopSideBySide() throws Exception {
        FakeHost host = FakeHost.linux(root, "systemctl");
        CountDownLatch stops = new CountDownLatch(2);

        new SystemdServices(host.commands(command -> {
            stops.countDown();
            return stops.await(1, TimeUnit.MINUTES) ? FakeHost.failed("acme".equals(command.getLast()) ? 5 : 0) : FakeHost.failed(1);
        }), root).stop(BOTH);

        assertThat(host.arguments()).containsExactlyInAnyOrder(List.of("stop", "acme"), List.of("stop", "acme-admin"));
        assertThat(host.ran).allMatch(command -> command.timeout().equals(FakeHost.CONTROL));
        assertThatThrownBy(() -> new SystemdServices(host.commands(command -> FakeHost.failed("acme".equals(command.getLast()) ? 0 : 1)), root).stop(BOTH))
                .isInstanceOf(ServiceCommandException.class).hasMessage("systemctl stop acme-admin failed (exit 1)");
        assertThatThrownBy(() -> new SystemdServices(host.commands(_ -> FakeHost.timedOut()), root).stop(List.of("acme")))
                .hasMessage("systemctl stop acme timed out");
    }

    // TODO-CASE start, restart, enable, disable and daemon-reload are these systemctl commands, each within its limit
    @Test
    void theOtherCommands() throws Exception {
        FakeHost host = FakeHost.linux(root, "systemctl");
        SystemdServices services = new SystemdServices(host.commands(_ -> FakeHost.ok("")), root);

        services.daemonReload();
        services.enable(BOTH);
        services.enableNow("acme-updater.path");
        services.restart(BOTH);
        services.start(BOTH);
        services.disableNow("acme-updater.path");
        services.start(List.of());
        services.enable(List.of());
        services.holdStarts(BOTH);
        services.releaseStarts();
        services.keepOff(BOTH);
        services.endHold();

        assertThat(host.arguments()).containsExactly(
                List.of("daemon-reload"), List.of("enable", "acme", "acme-admin"), List.of("enable", "--now", "acme-updater.path"),
                List.of("restart", "acme", "acme-admin"), List.of("start", "acme", "acme-admin"), List.of("disable", "--now", "acme-updater.path"));
        assertThat(host.ran).extracting(ToolProcess.Command::timeout)
                .containsExactly(FakeHost.MANAGE, FakeHost.MANAGE, FakeHost.MANAGE, FakeHost.CONTROL, FakeHost.CONTROL, FakeHost.MANAGE);
        assertThat(services.keptOff("acme")).isFalse();
        assertThatThrownBy(() -> new SystemdServices(host.commands(_ -> FakeHost.failed(1)), root).restart(BOTH))
                .hasMessage("systemctl restart acme acme-admin failed (exit 1)");
        assertThatThrownBy(() -> services.start(List.of("-evil"))).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a program is run as the account that the unit names, through runuser, and what is missing is said
    @Test
    void theAccountOfTheUnit() throws Exception {
        FakeHost host = FakeHost.linux(root, "systemctl", "runuser");
        Path units = Files.createDirectory(root.resolve("units"));
        SystemdServices services = new SystemdServices(host.commands(_ -> FakeHost.ok("")), units);

        assertThat(services.runAs("acme")).isInstanceOf(ServiceManager.RunAs.Unknown.class);
        Path unit = Files.writeString(units.resolve("acme.service"), "[Service]\nType=simple\n");
        assertThat(services.runAs("acme")).isEqualTo(new ServiceManager.RunAs.Unknown("the unit " + unit + " names no account"));
        Files.writeString(unit, "[Service]\nUser=svc\nGroup=svc\n");
        Path runuser = host.tools().require("runuser");
        assertThat(services.runAs("acme")).isEqualTo(new ServiceManager.RunAs.Account("svc", List.of(runuser.toString(), "-u", "svc", "--")));
        Files.delete(runuser);
        assertThat(services.runAs("acme")).isEqualTo(new ServiceManager.RunAs.Unknown("the host has no runuser"));
    }

    // TODO-CASE a host without systemctl is a failure that names the tool
    @Test
    void aHostWithoutSystemctl() throws IOException {
        FakeHost host = FakeHost.linux(root);

        assertThatThrownBy(() -> new SystemdServices(host.commands(_ -> FakeHost.ok("")), root).state("acme"))
                .isInstanceOf(IOException.class).hasMessage("Required system tool not found: systemctl");
    }
}
