// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.process.ServiceFileText;
import io.github.jaeseongs95.commons.process.WindowsCommandLine;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;

/**
 * The files a scheduler reads an entry from: their text, their usual places, and writing and removing them in a folder that is pinned against a link that takes its place. Every
 * value refuses a control character, half of a surrogate pair and the code points XML 1.0 excludes ({@link ServiceFileText}).
 */
public final class AutostartFiles {

    private static final String WINDOWS_TASK_TEMPLATE = "resident-task.template";
    private static final Pattern TEMPLATE_VALUE = Pattern.compile("\\{([a-zA-Z]+)}");
    /** An argument that systemd takes as it is written, without quotes. */
    private static final Pattern PLAIN_WORD = Pattern.compile("[A-Za-z0-9_=:,./-]+");

    private AutostartFiles() {
    }

    /**
     * The usual place of a user unit of systemd.
     *
     * @param configDir the configuration folder of the user ({@code XDG_CONFIG_HOME}, or {@code .config} in the home folder)
     * @param name      the name of the entry
     * @return {@code <configDir>/systemd/user/<name>.service}
     * @throws IllegalArgumentException when {@code name} is not one of an entry
     */
    public static Path systemdUnitPath(Path configDir, String name) {
        return configDir.resolve("systemd").resolve("user").resolve(AutostartEntry.requireName(name) + ".service");
    }

    /**
     * The usual place of a launch agent of a user.
     *
     * @param homeDir the home folder of the user
     * @param label   the label of the entry
     * @return {@code <homeDir>/Library/LaunchAgents/<label>.plist}
     * @throws IllegalArgumentException when {@code label} is not one of an entry
     */
    public static Path launchdPlistPath(Path homeDir, String label) {
        return homeDir.resolve("Library").resolve("LaunchAgents").resolve(AutostartEntry.requireName(label) + ".plist");
    }

    /**
     * The text of a user unit of systemd that runs the command once with {@code startArgument} at sign-in and with {@code stopArgument} when it is stopped, and that leaves the
     * processes the command started running ({@code KillMode=process}).
     *
     * @param headerComment one line of comment at the head of the file, without the {@code #}
     * @param description   the description of the unit, one line
     * @param command       the program and the arguments both runs begin with
     * @param startArgument the last argument of the start: letters, digits and {@code _=:,./-}
     * @param stopArgument  the last argument of the stop, likewise
     * @param startTimeout  how long the start may take before systemd gives it up; whole seconds
     * @return the text
     * @throws IllegalArgumentException when the time is not positive whole seconds, the command is empty, an argument of start or stop is no such word, a line is not one line or ends in a backslash, or a word holds a
     *     refused character
     */
    public static String systemdUnit(String headerComment, String description, List<String> command, String startArgument, String stopArgument,
            Duration startTimeout) {
        if (!startTimeout.isPositive() || startTimeout.getNano() != 0) {
            throw new IllegalArgumentException("The time of a start is positive whole seconds: " + startTimeout);
        }
        requireLine(headerComment);
        requireLine(description);
        requireCommand(command);
        if (!PLAIN_WORD.matcher(startArgument).matches() || !PLAIN_WORD.matcher(stopArgument).matches()) {
            throw new IllegalArgumentException("The argument of a start or a stop is a plain word");
        }
        StringBuilder words = new StringBuilder();
        for (String word : command) {
            if (!words.isEmpty()) {
                words.append(' ');
            }
            words.append(ServiceFileText.systemdWord(word));
        }
        return "# " + headerComment + "\n"
                + "[Unit]\n"
                // systemd expands a percent sign in a description
                + "Description=" + description.replace("%", "%%") + "\n"
                + "[Service]\n"
                + "Type=oneshot\n"
                + "RemainAfterExit=yes\n"
                + "TimeoutStartSec=" + startTimeout.toSeconds() + "\n"
                + "KillMode=process\n"
                + "ExecStart=" + words + " " + startArgument + "\n"
                + "ExecStop=" + words + " " + stopArgument + "\n"
                + "[Install]\n"
                + "WantedBy=default.target\n";
    }

    /**
     * The text of a launch agent that runs the command when it is loaded, at sign-in too, and leaves the processes the command started running.
     *
     * @param label   the label of the entry
     * @param command the program and its arguments
     * @return the text
     * @throws IllegalArgumentException when the label is not one of an entry, the command is empty or a word holds a refused character
     */
    public static String launchdPlist(String label, List<String> command) {
        AutostartEntry.requireName(label);
        requireCommand(command);
        StringBuilder out = new StringBuilder();
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        out.append("<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"https://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n");
        out.append("<plist version=\"1.0\">\n");
        out.append("<dict>\n");
        out.append("  <key>Label</key><string>").append(ServiceFileText.xmlText(label)).append("</string>\n");
        out.append("  <key>ProgramArguments</key>\n");
        out.append("  <array>\n");
        for (String word : command) {
            out.append("    <string>").append(ServiceFileText.xmlText(word)).append("</string>\n");
        }
        out.append("  </array>\n");
        out.append("  <key>RunAtLoad</key><true/>\n");
        out.append("  <key>AbandonProcessGroup</key><true/>\n");
        out.append("</dict>\n");
        out.append("</plist>\n");
        return out.toString();
    }

    /**
     * The task of Windows that runs the command of the entry at each logon of {@code user}: with the least privilege, hidden, without a time limit and as one instance. A trigger
     * without a user would mean the logon of anybody, which only an administrator may register.
     */
    static String windowsTask(AutostartEntry entry, String user) throws IOException {
        List<String> command = entry.command();
        Map<String, String> values = Map.of(
                "description", entry.description(),
                "user", user,
                "command", command.getFirst(),
                "arguments", command.size() == 1 ? "" : WindowsCommandLine.of(command.subList(1, command.size())),
                "workingDirectory", entry.workingDirectory().toString());
        String template;
        try (InputStream in = Objects.requireNonNull(AutostartFiles.class.getResourceAsStream(WINDOWS_TASK_TEMPLATE), WINDOWS_TASK_TEMPLATE)) {
            template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        // one pass over the template, so a brace in a path is never taken for a value of the template
        Matcher placeholders = TEMPLATE_VALUE.matcher(template);
        StringBuilder task = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-16\"?>\n");
        while (placeholders.find()) {
            String value = Objects.requireNonNull(values.get(placeholders.group(1)), placeholders.group(1));
            placeholders.appendReplacement(task, Matcher.quoteReplacement(ServiceFileText.xmlText(value)));
        }
        placeholders.appendTail(task);
        return task.toString();
    }

    /**
     * The launcher of Java that opens no console window: the plain file {@code javaw.exe} beside {@code javaExecutable} where there is one, {@code javaExecutable} otherwise. For
     * the entry of a task of Windows, whose start at logon would otherwise show a window.
     *
     * @param javaExecutable the Java program
     * @return the program to register
     * @throws IOException when the file beside it cannot be looked at
     */
    public static Path windowlessLauncher(Path javaExecutable) throws IOException {
        Path parent = javaExecutable.getParent();
        if (parent == null) {
            return javaExecutable;
        }
        Path candidate = parent.resolve("javaw.exe");
        return PathGuards.attributesIfPresent(candidate, LinkOption.NOFOLLOW_LINKS)
                .filter(attributes -> !PathGuards.isLinkOrReparse(attributes) && attributes.isRegularFile())
                .map(_ -> candidate)
                .orElse(javaExecutable);
    }

    /**
     * Writes a definition file as UTF-8, private to its owner, in one step. The missing folders above it are made; a link or a junction among them is refused.
     *
     * @param file    the file
     * @param content its text
     * @throws IOException when it cannot be written
     */
    public static void write(Path file, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        Path absolute = file.toAbsolutePath();
        Path parent = Objects.requireNonNull(absolute.getParent(), "folder of the file");
        String name = Objects.requireNonNull(absolute.getFileName(), "name of the file").toString();
        PathGuards.requirePlainDirectories(parent, false);
        Files.createDirectories(parent);
        try (PinnedDirectory folder = PinnedDirectory.open(parent)) {
            folder.writeAtomic(name, bytes);
        }
    }

    /**
     * Removes a definition file if it is there. No folder is made, and a link is neither followed nor removed.
     *
     * @param file the file
     * @throws IOException when it is there and cannot be removed, or a folder above it is a link
     */
    public static void delete(Path file) throws IOException {
        Path absolute = file.toAbsolutePath();
        Path parent = Objects.requireNonNull(absolute.getParent(), "folder of the file");
        String name = Objects.requireNonNull(absolute.getFileName(), "name of the file").toString();
        PathGuards.requirePlainDirectories(parent, false);
        if (Files.notExists(parent, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (PinnedDirectory folder = PinnedDirectory.open(parent)) {
            folder.deleteIfExists(name);
        }
    }

    private static void requireCommand(List<String> command) {
        if (command.isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
    }

    /** A line of a unit that ends in a backslash takes the next line with it. */
    private static void requireLine(String line) {
        if (line.codePoints().anyMatch(Character::isISOControl) || line.endsWith("\\")) {
            throw new IllegalArgumentException("A line of a unit file holds no control character and does not end in a backslash");
        }
    }
}
