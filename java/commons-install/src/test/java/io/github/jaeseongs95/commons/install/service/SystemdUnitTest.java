// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The bytes of the systemd units. */
@VeridgerKind("UNIT")
class SystemdUnitTest {

    private static final List<String> HEADER = List.of("# Written by acme.", "# Follows systemd.exec(5).");

    private static SystemdUnit.Simple simple(List<String> readWritePaths) {
        return new SystemdUnit.Simple(HEADER, "acme: the server", List.of("network-online.target", "acme.service"), "acme", "/usr/bin/java -jar /opt/acme/a.jar",
                Duration.ofSeconds(5), readWritePaths);
    }

    // TODO-CASE the unit of a service that runs all the time is these bytes, closed in by the sandbox
    @Test
    void theUnitOfAService() {
        assertThat(simple(List.of("/etc/acme/driver-state", "/etc/acme/update")).text()).isEqualTo("""
                # Written by acme.
                # Follows systemd.exec(5).
                [Unit]
                Description=acme: the server
                After=network-online.target acme.service
                Wants=network-online.target

                [Service]
                Type=simple
                User=acme
                Group=acme
                ExecStart=/usr/bin/java -jar /opt/acme/a.jar
                SuccessExitStatus=143
                Restart=on-failure
                RestartSec=5
                NoNewPrivileges=true
                ProtectSystem=strict
                ReadWritePaths=/etc/acme/driver-state /etc/acme/update
                ProtectHome=true
                PrivateTmp=true
                PrivateDevices=true
                ProtectKernelTunables=true
                ProtectKernelModules=true
                ProtectControlGroups=true
                RestrictSUIDSGID=true
                LockPersonality=true
                RestrictAddressFamilies=AF_INET AF_INET6 AF_UNIX
                CapabilityBoundingSet=
                UMask=0077

                [Install]
                WantedBy=multi-user.target
                """);
        assertThat(simple(List.of()).text()).doesNotContain("ReadWritePaths").contains("ProtectSystem=strict\nProtectHome=true\n");
        assertThat(SystemdUnit.serviceAccountOf(simple(List.of()).text().lines().toList())).contains("acme");
        assertThat(SystemdUnit.serviceAccountOf(List.of("[Service]", "User="))).isEqualTo(Optional.empty());
    }

    // TODO-CASE the oneshot unit and the path unit that starts it are these bytes
    @Test
    void theOneshotAndThePathUnit() {
        assertThat(new SystemdUnit.Oneshot(List.of(), "acme updater", List.of("network-online.target"), "\"/opt/acme/update.sh\" --name=acme").text()).isEqualTo("""
                [Unit]
                Description=acme updater
                After=network-online.target

                [Service]
                Type=oneshot
                ExecStart="/opt/acme/update.sh" --name=acme
                """);
        assertThat(new SystemdUnit.PathWatch(List.of(), "Watch /etc/acme/request for updates", "/etc/acme/request", "acme-updater.service").text()).isEqualTo("""
                [Unit]
                Description=Watch /etc/acme/request for updates

                [Path]
                PathExists=/etc/acme/request
                Unit=acme-updater.service

                [Install]
                WantedBy=multi-user.target
                """);
    }

    // TODO-CASE a value never adds a line or a specifier to a unit
    @Test
    void aValueAddsNoSetting() {
        for (String value : List.of("a\nUser=root", "a\r", "ends in \\", " ")) {
            assertThatThrownBy(() -> new SystemdUnit.Oneshot(List.of(), value, List.of(), "x")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new SystemdUnit.Oneshot(List.of(), "d", List.of(), value)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new SystemdUnit.Oneshot(List.of("User=root"), "d", List.of(), "x")).isInstanceOf(IllegalArgumentException.class);
        for (String path : List.of("relative", "/a b", "/a%h", "/a\"")) {
            assertThatThrownBy(() -> simple(List.of(path))).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(new SystemdUnit.PathWatch(List.of(), "100% sure", "/a/%h", "a.service").text())
                .contains("Description=100%% sure\n", "PathExists=/a/%%h\n");
    }
}
