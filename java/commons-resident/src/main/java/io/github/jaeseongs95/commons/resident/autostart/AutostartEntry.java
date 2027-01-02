// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident.autostart;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * One entry that starts a program at the sign-in of the user.
 *
 * @param name             what the scheduler knows the entry by (the label of launchd): letters, digits, spaces, dots, underscores and dashes, at most 64, beginning with a letter or digit
 * @param command          the program and its arguments
 * @param workingDirectory the folder the program runs in
 * @param description      one line that says what the entry is
 * @param definitionFile   the file the scheduler reads the entry from, which launchd needs; {@code null} where the scheduler takes none
 */
public record AutostartEntry(String name, List<String> command, Path workingDirectory, String description, @Nullable Path definitionFile) {

    /** No separator of paths and of options, and neither a dash nor a space in front. */
    private static final Pattern SAFE_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9 ._-]{0,63}$");

    /**
     * Checks and copies.
     *
     * @throws NullPointerException when a component other than {@code definitionFile} is null
     * @throws IllegalArgumentException when the name is not one ({@link #requireName}), the command is empty, a word of it is blank, or a word or the description holds a NUL
     *     character or a line break
     */
    public AutostartEntry {
        requireName(name);
        command = List.copyOf(command);
        if (command.isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
        if (command.stream().anyMatch(word -> word.isBlank() || holdsBreak(word))) {
            throw new IllegalArgumentException("command argument must not be blank or contain control breaks");
        }
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        if (holdsBreak(description)) {
            throw new IllegalArgumentException("description must not contain line breaks or NUL");
        }
    }

    /**
     * Gives back a name that an entry may have, which cannot be read as an option of a scheduler or lead out of its folder.
     *
     * @param name the name
     * @return {@code name}
     * @throws NullPointerException when {@code name} is null
     * @throws IllegalArgumentException when it is not such a name
     */
    public static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (!SAFE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("autostart entry name must match " + SAFE_NAME.pattern());
        }
        return name;
    }

    private static boolean holdsBreak(String text) {
        return text.indexOf('\0') >= 0 || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0;
    }
}
