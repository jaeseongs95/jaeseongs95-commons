// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.base.SideBySide;

/**
 * The services of systemd, controlled with {@code systemctl}. A unit that is not installed is told as {@link ServiceManager.Phase#INACTIVE} by {@link #state}, as systemd
 * tells it, and {@link #stop} passes it over. A stop takes back a restart that is due, so nothing has to be held, and no service is ever {@link #keptOff kept off}.
 */
public final class SystemdServices implements ServiceManager {

    /** The exit code of {@code systemctl stop} for a unit that is not installed. */
    private static final int NOT_INSTALLED = 5;

    private final ServiceCommands commands;
    private final Path unitDirectory;

    /**
     * The services of this host.
     *
     * @param commands how the tools are run
     * @param unitDirectory where the units of the services are, such as {@code /etc/systemd/system}
     */
    public SystemdServices(ServiceCommands commands, Path unitDirectory) {
        this.commands = Objects.requireNonNull(commands, "commands");
        this.unitDirectory = Objects.requireNonNull(unitDirectory, "unitDirectory");
    }

    @Override
    public State state(String service) throws IOException, InterruptedException {
        ServiceNames.require(service);
        ToolAnswer answer = commands.run(command("show", "-p", "ActiveState", "-p", "SubState", "-p", "NRestarts", service), commands.query());
        if (!answer.succeeded()) {
            throw new ServiceCommandException("systemctl show " + service, answer);
        }
        return parse(answer.stdout());
    }

    /** The state that the {@code Name=value} lines of {@code systemctl show} tell. */
    static State parse(String output) {
        String activeState = "unknown";
        String subState = "unknown";
        long restarts = 0;
        for (String line : output.split("\\R")) {
            int separator = line.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String key = line.substring(0, separator).strip();
            String value = line.substring(separator + 1).strip();
            if (value.isEmpty()) {
                continue;
            }
            switch (key) {
                case "ActiveState" -> activeState = value;
                case "SubState" -> subState = value;
                case "NRestarts" -> restarts = count(value);
                default -> {
                }
            }
        }
        return new State(phase(activeState, subState), activeState, subState, restarts);
    }

    private static Phase phase(String activeState, String subState) {
        if (subState.startsWith("auto-restart")) {
            return Phase.AUTO_RESTART;
        }
        return switch (activeState) {
            // a unit that reloads or refreshes is at work, as `systemctl is-active` says too
            case "active", "reloading", "refreshing" -> Phase.ACTIVE;
            case "activating" -> Phase.ACTIVATING;
            case "deactivating" -> Phase.DEACTIVATING;
            case "failed" -> Phase.FAILED;
            case "inactive" -> Phase.INACTIVE;
            default -> Phase.UNKNOWN;
        };
    }

    private static long count(String value) {
        try {
            return Math.max(0, Long.parseLong(value));
        } catch (NumberFormatException malformed) {
            System.getLogger(SystemdServices.class.getName()).log(System.Logger.Level.DEBUG, "NRestarts is no number: {0}", malformed.getClass().getName());
            return 0;
        }
    }

    @Override
    public void stop(List<String> services) throws IOException, InterruptedException {
        // one command for each unit, side by side: they stop together, and an absent unit does not hide the failure of another
        SideBySide.run(ServiceNames.requireAll(services).stream().<SideBySide.Step>map(service -> () -> {
            ToolAnswer answer = commands.run(command("stop", service), commands.control());
            if (answer.timedOut() || answer.exitCode() != 0 && answer.exitCode() != NOT_INSTALLED) {
                throw new ServiceCommandException("systemctl stop " + service, answer);
            }
        }).toList());
    }

    @Override
    public void start(List<String> services) throws IOException, InterruptedException {
        together("start", services);
    }

    /**
     * Restarts services, which starts those that are stopped.
     *
     * @param services their names; none is nothing to do
     * @throws IOException when a service cannot be restarted
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void restart(List<String> services) throws IOException, InterruptedException {
        together("restart", services);
    }

    private void together(String verb, List<String> services) throws IOException, InterruptedException {
        List<String> names = ServiceNames.requireAll(services);
        if (!names.isEmpty()) {
            commands.require(command(Stream.concat(Stream.of(verb), names.stream()).toArray(String[]::new)), commands.control(),
                    "systemctl " + verb + " " + String.join(" ", names));
        }
    }

    /**
     * Lets units start with the host.
     *
     * @param units their names; none is nothing to do
     * @throws IOException when a unit cannot be enabled
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void enable(List<String> units) throws IOException, InterruptedException {
        List<String> names = ServiceNames.requireAll(units);
        if (!names.isEmpty()) {
            commands.require(command(Stream.concat(Stream.of("enable"), names.stream()).toArray(String[]::new)), commands.manage(),
                    "systemctl enable " + String.join(" ", names));
        }
    }

    /**
     * Lets a unit start with the host and starts it now.
     *
     * @param unit its name, such as {@code name.path}
     * @throws IOException when it cannot be done
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void enableNow(String unit) throws IOException, InterruptedException {
        commands.require(command("enable", "--now", ServiceNames.require(unit)), commands.manage(), "systemctl enable --now " + unit);
    }

    /**
     * Keeps a unit from starting with the host and stops it now.
     *
     * @param unit its name
     * @throws IOException when it cannot be done
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void disableNow(String unit) throws IOException, InterruptedException {
        commands.require(command("disable", "--now", ServiceNames.require(unit)), commands.manage(), "systemctl disable --now " + unit);
    }

    /**
     * Makes systemd read the units again.
     *
     * @throws IOException when it cannot
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void daemonReload() throws IOException, InterruptedException {
        commands.require(command("daemon-reload"), commands.manage(), "systemctl daemon-reload");
    }

    private List<String> command(String... arguments) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(commands.tools().require("systemctl").toString());
        command.addAll(List.of(arguments));
        return command;
    }

    /** Nothing to do: a stop takes back a restart that is due. */
    @Override
    public void holdStarts(List<String> services) {
        ServiceNames.requireAll(services);
    }

    /** Nothing to do: nothing is held. */
    @Override
    public void releaseStarts() {
    }

    /** Nothing to do: nothing is held. */
    @Override
    public void endHold() {
    }

    /** Nothing to do: no service is ever kept off, since none is disabled by a hold. */
    @Override
    public void keepOff(List<String> services) {
        ServiceNames.requireAll(services);
    }

    @Override
    public boolean keptOff(String service) {
        return false;
    }

    @Override
    public RunAs runAs(String service) throws IOException {
        Path unit = unitDirectory.resolve(ServiceNames.require(service) + ".service");
        if (!Files.isRegularFile(unit)) {
            return new RunAs.Unknown("there is no unit " + unit);
        }
        Optional<String> account = SystemdUnit.serviceAccountOf(Files.readAllLines(unit));
        if (account.isEmpty()) {
            return new RunAs.Unknown("the unit " + unit + " names no account");
        }
        Path runuser;
        try {
            runuser = commands.tools().require("runuser");
        } catch (IOException missing) {
            System.getLogger(SystemdServices.class.getName()).log(System.Logger.Level.DEBUG, "runuser is not there: {0}", missing.getClass().getName());
            return new RunAs.Unknown("the host has no runuser");
        }
        return new RunAs.Account(account.orElseThrow(), List.of(runuser.toString(), "-u", account.orElseThrow(), "--"));
    }
}
