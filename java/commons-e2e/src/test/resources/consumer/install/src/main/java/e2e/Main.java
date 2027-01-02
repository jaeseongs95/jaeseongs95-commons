// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.jaeseongs95.commons.install.health.ReadinessPolling;
import io.github.jaeseongs95.commons.install.service.SystemdUnit;

/** Renders a systemd unit and waits for a check that fails once. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        String unit = new SystemdUnit.Simple(List.of("# e2e"), "e2e service", List.of("network-online.target"), "e2e", "/usr/bin/java -version",
                Duration.ofSeconds(5), List.of()).text();
        System.out.println("e2e.unit.exec=" + unit.lines().anyMatch("ExecStart=/usr/bin/java -version"::equals));

        AtomicInteger asked = new AtomicInteger();
        new ReadinessPolling(ceiling -> ReadinessPolling.waits(Duration.ofMillis(5), ceiling), Clock.systemUTC(), Duration.ofSeconds(30))
                .await(() -> asked.incrementAndGet() < 2 ? java.util.Optional.of(new IOException("not yet")) : java.util.Optional.empty());
        System.out.println("e2e.ready.asked=" + asked.get());
    }
}
