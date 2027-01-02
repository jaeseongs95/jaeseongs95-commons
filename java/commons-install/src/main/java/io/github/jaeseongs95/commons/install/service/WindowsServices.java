// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.jaeseongs95.commons.base.SideBySide;
import io.github.jaeseongs95.commons.files.PathGuards;

/**
 * The services of Windows that run behind a WinSW wrapper: {@code <name>.exe} in the folder of the programs, with its configuration beside it ({@link WinswConfig}). The
 * state of a service is asked of {@code sc.exe}, which names it in every language of the system; a service is stopped and started by its wrapper.
 *
 * <p>Not safe for use by several threads at once, except that it stops and starts the services of one call side by side itself.
 */
public final class WindowsServices implements ServiceManager {

    /** The state line of {@code sc query}: the number of the state and its name. The label before the colon is in the language of the system, the name is not. */
    private static final Pattern STATE = Pattern.compile(
            "(?m)^[^:\\r\\n]+:\\s*[1-7]\\s+(STOPPED|START_PENDING|STOP_PENDING|RUNNING|CONTINUE_PENDING|PAUSE_PENDING|PAUSED)\\s*$");

    private final ServiceCommands commands;
    private final Path lib;
    private final ServiceStartHold hold = new ServiceStartHold();

    /**
     * The services whose wrappers are in {@code lib}.
     *
     * @param commands how the tools are run
     * @param lib the folder of the programs and the wrappers, where only an administrator writes
     */
    public WindowsServices(ServiceCommands commands, Path lib) {
        this.commands = Objects.requireNonNull(commands, "commands");
        this.lib = lib.toAbsolutePath().normalize();
    }

    /**
     * The wrapper of a service.
     *
     * @param service its name
     * @return the path of {@code <name>.exe} in the folder of the programs
     */
    public Path wrapper(String service) {
        return lib.resolve(ServiceNames.require(service) + ".exe");
    }

    /**
     * Whether the wrapper of a service is there as a plain file.
     *
     * @param service its name
     * @return {@code true} if it is
     * @throws IOException when it cannot be told, or a link is in the way
     */
    public boolean hasWrapper(String service) throws IOException {
        Optional<BasicFileAttributes> attributes = PathGuards.readPlainIfPresent(wrapper(service));
        return attributes.isPresent() && attributes.orElseThrow().isRegularFile();
    }

    @Override
    public State state(String service) throws IOException, InterruptedException {
        ToolAnswer answer = sc(List.of("query", ServiceNames.require(service)), commands.query());
        if (!answer.timedOut() && answer.exitCode() == ServiceStartHold.NO_SUCH_SERVICE) {
            return new State(Phase.ABSENT, "NonExistent", "NonExistent", 0);
        }
        String step = "sc.exe query " + service;
        if (!answer.succeeded()) {
            throw new ServiceCommandException(step, answer);
        }
        Matcher state = STATE.matcher(answer.stdout());
        if (!state.find()) {
            throw new IOException(step + " names no state of the service");
        }
        return switch (state.group(1)) {
            case "STOPPED" -> of(Phase.INACTIVE, "Stopped");
            case "RUNNING" -> of(Phase.ACTIVE, "Started");
            case "START_PENDING", "CONTINUE_PENDING" -> of(Phase.ACTIVATING, state.group(1));
            case "STOP_PENDING", "PAUSE_PENDING" -> of(Phase.DEACTIVATING, state.group(1));
            default -> of(Phase.UNKNOWN, state.group(1));
        };
    }

    private static State of(Phase phase, String word) {
        return new State(phase, word, word, 0);
    }

    @Override
    public void stop(List<String> services) throws IOException, InterruptedException {
        SideBySide.run(ServiceNames.requireAll(services).stream().<SideBySide.Step>map(service -> () -> stop(service)).toList());
    }

    private void stop(String service) throws IOException, InterruptedException {
        Phase phase = state(service).phase();
        if (phase == Phase.ABSENT || phase == Phase.INACTIVE) {
            return;
        }
        if (!hasWrapper(service)) {
            throw new IOException("the service " + service + " runs, but its wrapper is missing: " + wrapper(service));
        }
        commands.require(List.of(wrapper(service).toString(), "stop", "/stopwait"), commands.control(), service + ".exe stop");
    }

    @Override
    public void start(List<String> services) throws IOException, InterruptedException {
        SideBySide.run(ServiceNames.requireAll(services).stream()
                .filter(service -> !keptOff(service))
                .<SideBySide.Step>map(service -> () -> commands.require(List.of(wrapper(service).toString(), "start"), commands.control(), service + ".exe start"))
                .toList());
    }

    @Override
    public void holdStarts(List<String> services) throws IOException, InterruptedException {
        for (String service : ServiceNames.requireAll(services)) {
            hold.hold(this::sc, service, lib);
        }
    }

    @Override
    public void releaseStarts() throws IOException {
        hold.release(this::sc);
    }

    @Override
    public void endHold() throws IOException {
        hold.end(lib);
    }

    @Override
    public void keepOff(List<String> services) throws IOException, InterruptedException {
        for (String service : ServiceNames.requireAll(services)) {
            hold.keepOff(this::sc, service);
        }
    }

    @Override
    public boolean keptOff(String service) {
        return hold.keptOff(service);
    }

    @Override
    public RunAs runAs(String service) {
        ServiceNames.require(service);
        return new RunAs.Caller();
    }

    /**
     * Makes the service of a wrapper known to Windows under an account, started on demand, without running the wrapper. A virtual account is known only from then on, so
     * files can be given to it before the service starts.
     *
     * @param service its name
     * @param logonName the account as {@code sc.exe} takes it, such as {@code NT AUTHORITY\LocalService}
     * @throws IOException when it cannot be made
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void create(String service, String logonName) throws IOException, InterruptedException {
        List<String> arguments = List.of("create", service, "binPath=", "\"" + wrapper(service) + "\"", "start=", "demand", "obj=", logonName);
        require(arguments, "sc.exe create " + service);
    }

    /**
     * Registers a service as its wrapper says. A registration that is there is removed first, because the wrapper refuses to install twice; one that is not there makes that
     * step fail, which says nothing.
     *
     * @param service its name
     * @throws IOException when the wrapper cannot install it
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void register(String service) throws IOException, InterruptedException {
        String wrapper = wrapper(service).toString();
        commands.run(List.of(wrapper, "uninstall"), commands.manage());
        commands.require(List.of(wrapper, "install"), commands.manage(), service + ".exe install");
    }

    /**
     * Sets the account that a registered service runs as.
     *
     * @param service its name
     * @param logonName the account as {@code sc.exe} takes it
     * @throws IOException when it cannot be set
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void configureAccount(String service, String logonName) throws IOException, InterruptedException {
        require(List.of("config", ServiceNames.require(service), "obj=", logonName), "sc.exe config " + service);
    }

    /**
     * Removes the registration of a service; one that is not installed is passed over.
     *
     * @param service its name
     * @throws IOException when it cannot be removed
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void delete(String service) throws IOException, InterruptedException {
        if (state(service).phase() != Phase.ABSENT) {
            require(List.of("delete", service), "sc.exe delete " + service);
        }
    }

    private void require(List<String> arguments, String step) throws IOException, InterruptedException {
        ToolAnswer answer = sc(arguments, commands.manage());
        if (!answer.succeeded()) {
            throw new ServiceCommandException(step, answer);
        }
    }

    private ToolAnswer sc(List<String> arguments) throws IOException, InterruptedException {
        return sc(arguments, commands.manage());
    }

    private ToolAnswer sc(List<String> arguments, Duration limit) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(commands.tools().require("sc.exe").toString());
        command.addAll(arguments);
        return commands.run(command, limit);
    }
}
