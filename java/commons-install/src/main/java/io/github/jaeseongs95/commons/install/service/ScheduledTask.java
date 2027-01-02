// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.process.ServiceFileText;
import io.github.jaeseongs95.commons.securefiles.PrivateTemp;

/**
 * A task of the Windows Task Scheduler that runs a program again and again as SYSTEM with its highest rights; a run that is still going is not joined by a second one.
 *
 * @param description what the task is
 * @param interval how often it is started, from 1 minute to 31 days, in whole seconds
 * @param executionLimit the longest a run may take before the scheduler ends it, in whole seconds, or {@code null} for no limit (without one the scheduler ends a task
 *     after three days)
 * @param command the program
 * @param arguments its arguments, as one command line
 * @param workingDirectory the folder it starts in
 */
public record ScheduledTask(String description, Duration interval, @Nullable Duration executionLimit, String command, String arguments, String workingDirectory) {

    private static final Pattern VALUE = Pattern.compile("\\{([a-zA-Z]+)}");
    private static final String TEMPLATE = "scheduled-task.template";

    /**
     * Checks the parts.
     *
     * @throws NullPointerException when a part other than the limit is {@code null}
     * @throws IllegalArgumentException when a time is out of range
     */
    public ScheduledTask {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        if (interval.getNano() != 0 || interval.compareTo(Duration.ofMinutes(1)) < 0 || interval.compareTo(Duration.ofDays(31)) > 0) {
            throw new IllegalArgumentException("The interval of a task is 1 minute to 31 days in whole seconds: " + interval);
        }
        if (executionLimit != null && (executionLimit.getNano() != 0 || executionLimit.isNegative() || executionLimit.isZero())) {
            throw new IllegalArgumentException("The limit of a run is positive whole seconds, or null for none: " + executionLimit);
        }
    }

    /**
     * The definition of the task.
     *
     * @return the XML, with {@code \n} as the line end
     * @throws IllegalArgumentException when a value holds a control character
     */
    public String xml() {
        Map<String, String> values = Map.of(
                "description", description,
                "interval", interval.toString(),
                // Duration.ZERO is "PT0S", which the scheduler takes for no limit
                "executionTimeLimit", Objects.requireNonNullElse(executionLimit, Duration.ZERO).toString(),
                "command", command,
                "arguments", arguments,
                "workingDirectory", workingDirectory);
        // one pass over the template, so a brace in a value is never taken for a value of the template
        return "<?xml version=\"1.0\" encoding=\"UTF-16\"?>\n"
                + VALUE.matcher(template()).replaceAll(name -> Matcher.quoteReplacement(ServiceFileText.xmlText(Objects.requireNonNull(values.get(name.group(1))))));
    }

    /**
     * The file that {@code schtasks.exe} reads: a byte order mark and {@link #xml()} in UTF-16LE.
     *
     * @return the bytes
     */
    public byte[] bytes() {
        byte[] body = xml().getBytes(StandardCharsets.UTF_16LE);
        return ByteBuffer.allocate(body.length + 2).put((byte) 0xFF).put((byte) 0xFE).put(body).array();
    }

    /**
     * Registers the task, replacing one of the same name. The definition is handed over in a file that only its owner can read or change, which is removed afterwards.
     *
     * @param commands how the tools are run
     * @param taskName the name of the task
     * @param folder where the file is made, a plain folder
     * @param filePrefix the start of the name of the file
     * @throws IOException when the file cannot be made or the task cannot be registered
     * @throws InterruptedException when the calling thread is interrupted
     */
    public void register(ServiceCommands commands, String taskName, Path folder, String filePrefix) throws IOException, InterruptedException {
        requireTaskName(taskName);
        byte[] content = bytes();
        Path schtasks = commands.tools().require("schtasks.exe");
        Path file = PrivateTemp.file(folder, filePrefix, ".xml");
        try (Closeable _ = () -> Files.deleteIfExists(file)) {
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
                // the stream writes until all is written; one write of a channel may take only a part
                Channels.newOutputStream(channel).write(content);
                channel.force(true);
            }
            commands.require(List.of(schtasks.toString(), "/create", "/f", "/tn", taskName, "/xml", file.toString()), commands.manage(),
                    "schtasks.exe /create " + taskName);
        }
    }

    /**
     * Removes a task.
     *
     * @param commands how the tools are run
     * @param taskName the name of the task
     * @throws IOException when it cannot be removed, also when there is none
     * @throws InterruptedException when the calling thread is interrupted
     */
    public static void delete(ServiceCommands commands, String taskName) throws IOException, InterruptedException {
        requireTaskName(taskName);
        commands.require(List.of(commands.tools().require("schtasks.exe").toString(), "/delete", "/f", "/tn", taskName), commands.manage(),
                "schtasks.exe /delete " + taskName);
    }

    private static void requireTaskName(String name) {
        if (name.isBlank() || name.startsWith("/") || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("invalid task name");
        }
    }

    private static String template() {
        try (InputStream in = ScheduledTask.class.getResourceAsStream(TEMPLATE)) {
            if (in == null) {
                throw new IllegalStateException("the resource " + TEMPLATE + " is missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new UncheckedIOException("the resource " + TEMPLATE + " cannot be read", unreadable);
        }
    }
}
