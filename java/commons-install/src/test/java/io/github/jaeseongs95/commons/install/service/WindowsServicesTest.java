// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.process.ToolProcess;

/** The services of Windows behind their wrappers. */
@VeridgerKind("UNIT")
class WindowsServicesTest {

    private static final List<String> BOTH = List.of("acme", "acme-admin");

    @TempDir
    Path root;

    private Path lib(String... wrappers) throws IOException {
        Path lib = Files.createDirectories(root.resolve("lib"));
        for (String wrapper : wrappers) {
            Files.writeString(lib.resolve(wrapper + ".exe"), "wrapper");
        }
        return lib;
    }

    private static String state(int number, String word) {
        return "SERVICE_NAME: acme\r\n        TYPE               : 10  WIN32_OWN_PROCESS\r\n        상태               : " + number + "  " + word
                + " \r\n                                (STOPPABLE, NOT_PAUSABLE)\r\n        WIN32_EXIT_CODE    : 0  (0x0)\r\n";
    }

    // TODO-CASE each state word of sc query is told as its phase, under a label in any language, and error 1060 as absent
    @Test
    void theStateIsReadInEveryLanguage() throws Exception {
        FakeHost host = FakeHost.windows(root);
        record Expected(String word, ServiceManager.Phase phase, String label) {
        }
        for (Expected expected : List.of(
                new Expected("STOPPED", ServiceManager.Phase.INACTIVE, "Stopped"),
                new Expected("START_PENDING", ServiceManager.Phase.ACTIVATING, "START_PENDING"),
                new Expected("STOP_PENDING", ServiceManager.Phase.DEACTIVATING, "STOP_PENDING"),
                new Expected("RUNNING", ServiceManager.Phase.ACTIVE, "Started"),
                new Expected("CONTINUE_PENDING", ServiceManager.Phase.ACTIVATING, "CONTINUE_PENDING"),
                new Expected("PAUSE_PENDING", ServiceManager.Phase.DEACTIVATING, "PAUSE_PENDING"),
                new Expected("PAUSED", ServiceManager.Phase.UNKNOWN, "PAUSED"))) {
            WindowsServices services = new WindowsServices(host.commands(_ -> FakeHost.ok(state(4, expected.word()))), lib());

            assertThat(services.state("acme")).isEqualTo(new ServiceManager.State(expected.phase(), expected.label(), expected.label(), 0));
        }
        assertThat(new WindowsServices(host.commands(_ -> FakeHost.failed(1060)), lib()).state("acme"))
                .isEqualTo(new ServiceManager.State(ServiceManager.Phase.ABSENT, "NonExistent", "NonExistent", 0));
        assertThat(host.ran.getLast().command().subList(1, 3)).containsExactly("query", "acme");
        assertThat(host.ran.getLast().timeout()).isEqualTo(FakeHost.QUERY);
    }

    // TODO-CASE a state query that fails, does not end or names no state is a failure that says which
    @Test
    void anUnreadableStateIsAFailure() throws IOException {
        FakeHost host = FakeHost.windows(root);
        Path lib = lib();

        assertThatThrownBy(() -> new WindowsServices(host.commands(_ -> FakeHost.failed(5)), lib).state("acme"))
                .isInstanceOfSatisfying(ServiceCommandException.class, failure -> assertThat(failure.answer().exitCode()).isEqualTo(5))
                .hasMessage("sc.exe query acme failed (exit 5)");
        assertThatThrownBy(() -> new WindowsServices(host.commands(_ -> FakeHost.timedOut()), lib).state("acme"))
                .isInstanceOf(ServiceCommandException.class).hasMessage("sc.exe query acme timed out");
        for (String word : List.of("ABSENT", "HALTED", "running")) {
            assertThatThrownBy(() -> new WindowsServices(host.commands(_ -> FakeHost.ok(state(4, word))), lib).state("acme"))
                    .isInstanceOf(IOException.class).hasMessage("sc.exe query acme names no state of the service");
        }
    }

    // TODO-CASE the services are held, stopped by their wrappers, released and started, each command within its limit
    @Test
    void anUpdateHoldsStopsReleasesAndStarts() throws Exception {
        FakeHost host = FakeHost.windows(root);
        Path lib = lib("acme", "acme-admin");
        WindowsServices services = new WindowsServices(host.commands(command -> {
            boolean admin = "acme-admin".equals(command.getLast());
            return switch (command.get(1)) {
                case "qc" -> FakeHost.ok("        START_TYPE         : 2   AUTO_START" + (admin ? "  (DELAYED)" : "") + "\n");
                case "query" -> FakeHost.ok(admin ? state(1, "STOPPED") : state(4, "RUNNING"));
                default -> FakeHost.ok("");
            };
        }), lib);

        services.holdStarts(BOTH);
        services.stop(BOTH);
        services.releaseStarts();
        services.start(BOTH);

        String mcp = lib.resolve("acme.exe").toString();
        assertThat(host.arguments().subList(0, 4)).containsExactly(
                List.of("qc", "acme"), List.of("config", "acme", "start=", "disabled"),
                List.of("qc", "acme-admin"), List.of("config", "acme-admin", "start=", "disabled"));
        assertThat(host.arguments().subList(4, 7)).containsExactlyInAnyOrder(List.of("query", "acme"), List.of("query", "acme-admin"), List.of("stop", "/stopwait"));
        assertThat(host.arguments().subList(7, 11)).containsExactly(
                List.of("qc", "acme"), List.of("config", "acme", "start=", "auto"),
                List.of("qc", "acme-admin"), List.of("config", "acme-admin", "start=", "delayed-auto"));
        assertThat(host.ran.subList(11, 13)).extracting(ToolProcess.Command::command)
                .containsExactlyInAnyOrder(List.of(mcp, "start"), List.of(lib.resolve("acme-admin.exe").toString(), "start"));
        for (ToolProcess.Command command : host.ran) {
            String verb = command.command().get(1);
            assertThat(command.timeout()).as(verb).isEqualTo(
                    "query".equals(verb) ? FakeHost.QUERY : "stop".equals(verb) || "start".equals(verb) ? FakeHost.CONTROL : FakeHost.MANAGE);
            assertThat(command.environment().remove().test("LD_PRELOAD")).isTrue();
        }
    }

    // TODO-CASE two services are stopped side by side, and a stop that fails does not keep the other from being stopped
    @Test
    void theServicesStopSideBySide() throws IOException {
        FakeHost host = FakeHost.windows(root);
        CountDownLatch stops = new CountDownLatch(2);
        WindowsServices services = new WindowsServices(host.commands(command -> {
            if ("query".equals(command.get(1))) {
                return FakeHost.ok(state(4, "RUNNING"));
            }
            stops.countDown();
            if (!stops.await(1, TimeUnit.MINUTES)) {
                throw new IOException("the other service was not asked to stop meanwhile");
            }
            return FakeHost.failed(command.getFirst().endsWith("acme.exe") ? 3 : 0);
        }), lib("acme", "acme-admin"));

        assertThatThrownBy(() -> services.stop(BOTH)).isInstanceOf(ServiceCommandException.class).hasMessage("acme.exe stop failed (exit 3)");
        assertThat(stops.getCount()).isZero();
    }

    // TODO-CASE a service that runs without its wrapper is not passed over, and one that is absent or stopped needs none
    @Test
    void aRunningServiceNeedsItsWrapper() throws Exception {
        FakeHost host = FakeHost.windows(root);
        Path lib = lib();

        new WindowsServices(host.commands(_ -> FakeHost.failed(1060)), lib).stop(BOTH);
        new WindowsServices(host.commands(_ -> FakeHost.ok(state(1, "STOPPED"))), lib).stop(BOTH);

        assertThatThrownBy(() -> new WindowsServices(host.commands(_ -> FakeHost.ok(state(4, "RUNNING"))), lib).stop(List.of("acme")))
                .isInstanceOf(IOException.class).hasMessage("the service acme runs, but its wrapper is missing: " + lib.resolve("acme.exe"));
        assertThat(host.arguments()).allMatch(arguments -> "query".equals(arguments.getFirst()));
    }

    // TODO-CASE a service that the operator disabled is not started and is disabled again after a new registration
    @Test
    void aServiceThatWasDisabledStaysOff() throws Exception {
        FakeHost host = FakeHost.windows(root);
        WindowsServices services = new WindowsServices(
                host.commands(command -> FakeHost.ok("qc".equals(command.get(1)) ? "        START_TYPE         : 4   DISABLED\n" : "")), lib("acme"));

        services.holdStarts(List.of("acme"));
        services.releaseStarts();
        services.start(List.of("acme"));
        services.keepOff(List.of("acme"));

        assertThat(services.keptOff("acme")).isTrue();
        assertThat(host.arguments()).doesNotContain(List.of("start"));
        assertThat(host.arguments().getLast()).containsExactly("config", "acme", "start=", "disabled");
    }

    // TODO-CASE a service is created, registered anew by its wrapper, given its account and deleted with these commands
    @Test
    void theRegistrationCommands() throws Exception {
        FakeHost host = FakeHost.windows(root);
        Path lib = lib("acme");
        WindowsServices services = new WindowsServices(host.commands(command -> switch (command.get(1)) {
            case "uninstall" -> FakeHost.failed(1);
            case "query" -> FakeHost.ok(state(1, "STOPPED"));
            default -> FakeHost.ok("");
        }), lib);
        String wrapper = lib.resolve("acme.exe").toString();

        services.create("acme", "NT SERVICE\\acme");
        services.register("acme");
        services.configureAccount("acme", "NT AUTHORITY\\LocalService");
        services.delete("acme");

        assertThat(host.arguments()).containsExactly(
                List.of("create", "acme", "binPath=", "\"" + wrapper + "\"", "start=", "demand", "obj=", "NT SERVICE\\acme"),
                List.of("uninstall"), List.of("install"),
                List.of("config", "acme", "obj=", "NT AUTHORITY\\LocalService"),
                List.of("query", "acme"), List.of("delete", "acme"));
        assertThat(services.runAs("acme")).isEqualTo(new ServiceManager.RunAs.Caller());
        assertThat(services.hasWrapper("acme")).isTrue();
        assertThat(services.hasWrapper("acme-admin")).isFalse();
    }

    // TODO-CASE a registration or deletion that fails is told, and an absent service is not deleted
    @Test
    void aFailedRegistrationIsTold() throws Exception {
        FakeHost host = FakeHost.windows(root);
        WindowsServices refused = new WindowsServices(host.commands(_ -> FakeHost.failed(5)), lib());

        assertThatThrownBy(() -> refused.create("acme", "x")).hasMessage("sc.exe create acme failed (exit 5)");
        assertThatThrownBy(() -> refused.register("acme")).hasMessage("acme.exe install failed (exit 5)");
        assertThatThrownBy(() -> refused.configureAccount("acme", "x")).hasMessage("sc.exe config acme failed (exit 5)");
        int before = host.ran.size();
        new WindowsServices(host.commands(_ -> FakeHost.failed(1060)), lib()).delete("acme");
        assertThat(host.ran).hasSize(before + 1);
    }

    // TODO-CASE a name that a tool could take for an option is refused before any tool runs
    @Test
    void anOptionIsNoServiceName() throws IOException {
        FakeHost host = FakeHost.windows(root);
        WindowsServices services = new WindowsServices(host.commands(_ -> FakeHost.ok("")), lib());

        for (String name : List.of("-evil", "/evil", "a b", "")) {
            assertThatThrownBy(() -> services.state(name)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> services.stop(List.of("acme", name))).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(host.ran).isEmpty();
    }
}
