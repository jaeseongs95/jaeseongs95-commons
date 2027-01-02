// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The texts of systemd units. Every value is checked to be one line that does not go on into the next, so that a value never adds a setting; a {@code %} of a description or
 * a path is doubled, so that systemd does not read a specifier. The command line of {@code ExecStart=} is the caller's: a word that needs quoting is quoted with
 * {@code ServiceFileText.systemdWord}.
 */
public final class SystemdUnit {

    private static final String USER = "User=";
    private static final String NETWORK = "network-online.target";
    /** A path that systemd reads as it is where it takes a list of paths. */
    private static final Pattern PLAIN_PATH = Pattern.compile("/[^\\s\"'\\\\%]*");
    private static final Pattern ACCOUNT = Pattern.compile("[^\\s%\"'\\\\-][^\\s%\"'\\\\]*");

    private SystemdUnit() {
    }

    /**
     * A service that runs all the time, closed in by the sandbox of systemd.exec(5): the file system is read-only for it but for the paths it may write, it has no
     * capability, sees no home folder and no devices, and what it creates is its owner's alone. Memory that is writable and executable stays allowed, which the compiler of
     * a Java machine needs. Exit status 143, of a Java program that ends on SIGTERM, is a success, and a failure restarts the service.
     *
     * @param comments the comment lines at the start, each beginning with {@code #}
     * @param description what {@code Description=} says
     * @param after the units this one starts after
     * @param account the user and group it runs as
     * @param execStart the command line
     * @param restartDelay how long systemd waits before it restarts a failed service; whole seconds
     * @param readWritePaths the absolute paths the service may write, none of them with blanks, quotes, a backslash or a {@code %}; none leaves all read-only
     */
    public record Simple(List<String> comments, String description, List<String> after, String account, String execStart, Duration restartDelay,
            List<String> readWritePaths) {

        /**
         * Checks and copies.
         *
         * @throws IllegalArgumentException when a value is not one as described
         */
        public Simple {
            comments = requireComments(comments);
            requireLine(description);
            after = ServiceNames.requireAll(after);
            requireAccount(account);
            requireLine(execStart);
            if (restartDelay.isNegative() || restartDelay.getNano() != 0) {
                throw new IllegalArgumentException("The restart delay is whole seconds: " + restartDelay);
            }
            readWritePaths = List.copyOf(readWritePaths);
            if (!readWritePaths.stream().allMatch(path -> PLAIN_PATH.matcher(path).matches() && path.codePoints().noneMatch(Character::isISOControl))) {
                throw new IllegalArgumentException("A path that a service may write is absolute and has no blank, quote, backslash or percent sign");
            }
        }

        /**
         * The unit.
         *
         * @return its text, with {@code \n} as the line end
         */
        public String text() {
            StringBuilder unit = new StringBuilder();
            comments.forEach(comment -> line(unit, comment));
            line(unit, "[Unit]");
            line(unit, "Description=" + specifierFree(description));
            line(unit, "After=" + String.join(" ", after));
            line(unit, "Wants=" + NETWORK);
            line(unit, "");
            line(unit, "[Service]");
            line(unit, "Type=simple");
            line(unit, USER + account);
            line(unit, "Group=" + account);
            line(unit, "ExecStart=" + execStart);
            line(unit, "SuccessExitStatus=143");
            line(unit, "Restart=on-failure");
            line(unit, "RestartSec=" + restartDelay.toSeconds());
            line(unit, "NoNewPrivileges=true");
            line(unit, "ProtectSystem=strict");
            if (!readWritePaths.isEmpty()) {
                line(unit, "ReadWritePaths=" + String.join(" ", readWritePaths));
            }
            line(unit, "ProtectHome=true");
            line(unit, "PrivateTmp=true");
            line(unit, "PrivateDevices=true");
            line(unit, "ProtectKernelTunables=true");
            line(unit, "ProtectKernelModules=true");
            line(unit, "ProtectControlGroups=true");
            line(unit, "RestrictSUIDSGID=true");
            line(unit, "LockPersonality=true");
            line(unit, "RestrictAddressFamilies=AF_INET AF_INET6 AF_UNIX");
            line(unit, "CapabilityBoundingSet=");
            line(unit, "UMask=0077");
            line(unit, "");
            line(unit, "[Install]");
            line(unit, "WantedBy=multi-user.target");
            return unit.toString();
        }
    }

    /**
     * A program that runs to its end when something starts it, such as a {@link PathWatch}.
     *
     * @param comments the comment lines at the start, each beginning with {@code #}
     * @param description what {@code Description=} says
     * @param after the units this one starts after
     * @param execStart the command line
     */
    public record Oneshot(List<String> comments, String description, List<String> after, String execStart) {

        /**
         * Checks and copies.
         *
         * @throws IllegalArgumentException when a value is not one as described
         */
        public Oneshot {
            comments = requireComments(comments);
            requireLine(description);
            after = ServiceNames.requireAll(after);
            requireLine(execStart);
        }

        /**
         * The unit.
         *
         * @return its text, with {@code \n} as the line end
         */
        public String text() {
            StringBuilder unit = new StringBuilder();
            comments.forEach(comment -> line(unit, comment));
            line(unit, "[Unit]");
            line(unit, "Description=" + specifierFree(description));
            line(unit, "After=" + String.join(" ", after));
            line(unit, "");
            line(unit, "[Service]");
            line(unit, "Type=oneshot");
            line(unit, "ExecStart=" + execStart);
            return unit.toString();
        }
    }

    /**
     * A watch that starts a unit when a file is there.
     *
     * @param comments the comment lines at the start, each beginning with {@code #}
     * @param description what {@code Description=} says
     * @param pathExists the absolute path of the file
     * @param unit the unit it starts
     */
    public record PathWatch(List<String> comments, String description, String pathExists, String unit) {

        /**
         * Checks and copies.
         *
         * @throws IllegalArgumentException when a value is not one as described
         */
        public PathWatch {
            comments = requireComments(comments);
            requireLine(description);
            requireLine(pathExists);
            if (!pathExists.startsWith("/")) {
                throw new IllegalArgumentException("The watched path is absolute");
            }
            ServiceNames.require(unit);
        }

        /**
         * The unit.
         *
         * @return its text, with {@code \n} as the line end
         */
        public String text() {
            StringBuilder text = new StringBuilder();
            comments.forEach(comment -> line(text, comment));
            line(text, "[Unit]");
            line(text, "Description=" + specifierFree(description));
            line(text, "");
            line(text, "[Path]");
            line(text, "PathExists=" + specifierFree(pathExists));
            line(text, "Unit=" + unit);
            line(text, "");
            line(text, "[Install]");
            line(text, "WantedBy=multi-user.target");
            return text.toString();
        }
    }

    /**
     * The account that a unit runs as.
     *
     * @param unit the lines of the unit
     * @return what its first {@code User=} line names, empty where it has none or an empty one
     */
    public static Optional<String> serviceAccountOf(List<String> unit) {
        return unit.stream().filter(line -> line.startsWith(USER)).map(line -> line.substring(USER.length())).findFirst().filter(name -> !name.isBlank());
    }

    private static List<String> requireComments(List<String> comments) {
        List<String> copy = List.copyOf(comments);
        for (String comment : copy) {
            requireLine(comment);
            if (!comment.startsWith("#")) {
                throw new IllegalArgumentException("A comment line of a unit begins with #");
            }
        }
        return copy;
    }

    private static void requireLine(String value) {
        Objects.requireNonNull(value, "value");
        // a backslash at the end makes systemd read the next line as part of this one
        if (value.isBlank() || value.endsWith("\\") || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("A value of a unit is one line that is not blank and does not end with a backslash");
        }
    }

    private static void requireAccount(String account) {
        requireLine(account);
        if (!ACCOUNT.matcher(account).matches()) {
            throw new IllegalArgumentException("An account of a unit is one word");
        }
    }

    private static String specifierFree(String value) {
        return value.replace("%", "%%");
    }

    private static void line(StringBuilder text, String line) {
        text.append(line).append('\n');
    }
}
