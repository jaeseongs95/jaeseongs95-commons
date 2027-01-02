// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The two answers to "is this a usable file name", kept apart because they ask different questions.
 *
 * <p>A name a person gives (a folder of a working folder, a file a program of theirs wrote) is usable when the file system the program runs on takes it:
 * {@link #acceptedByFileSystem(FileSystem, String)} asks that file system through {@link FileSystem#getPath}, and no other rule refuses it. A relative path that a
 * contract fixes for every machine follows one strict rule that every operating system answers the same way: {@link #isStrictPortableRelative(String)}. The strict rule refuses the
 * names that some file system of the three refuses (a reserved device name, a trailing dot or space, a colon, a backslash, a control character). So a name that passes is usable
 * on all of them.
 */
public final class FileNames {

    /** The longest relative path text the strict rule takes: Linux's {@code PATH_MAX}, past which no path can be opened there. */
    public static final int MAX_STRICT_PATH_LENGTH = 4096;

    private static final int FIRST_PRINTABLE = 32;
    private static final int DELETE = 127;
    private static final int LAST_C1_CONTROL = 0x9F;
    private static final Set<String> RESERVED_DEVICES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "CONIN$", "CONOUT$", "CLOCK$",
            "COM0", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "COM¹", "COM²", "COM³",
            "LPT0", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
            "LPT¹", "LPT²", "LPT³");

    private FileNames() {
    }

    /**
     * Returns whether the default file system accepts {@code name} as the name of one entry. See {@link #acceptedByFileSystem(FileSystem, String)}.
     *
     * @param name the candidate single entry name, or {@code null}
     * @return {@code true} when the default file system parses {@code name} as a single entry name
     */
    public static boolean acceptedByFileSystem(@Nullable String name) {
        return acceptedByFileSystem(FileSystems.getDefault(), name);
    }

    /**
     * Returns whether {@code fileSystem} takes {@code name} as the name of one entry: {@code FileSystem.getPath} does not refuse it ({@link InvalidPathException}), and what it makes of the
     * text is a single name that is the text itself (no root, no separator the file system reads, no {@code .} or {@code ..}). Nothing else is asked, so a name that this file
     * system takes is not refused for what another one would do with it. The entry may still not be creatable (a full disk, a name too long for the volume); that is the
     * creation's answer, not this one's.
     *
     * @param fileSystem the file system to test against
     * @param name the candidate single entry name, or {@code null}
     * @return {@code true} when {@code fileSystem} parses {@code name} as a single entry name
     * @throws NullPointerException when {@code fileSystem} is {@code null}
     */
    public static boolean acceptedByFileSystem(FileSystem fileSystem, @Nullable String name) {
        Objects.requireNonNull(fileSystem, "fileSystem");
        if (name == null || name.isEmpty()) {
            return false;
        }
        Path parsed;
        try {
            parsed = fileSystem.getPath(name);
        } catch (InvalidPathException refused) {
            log().log(System.Logger.Level.TRACE, "The file system takes no such name ({0})", refused.getClass().getSimpleName());
            return false;
        }
        Path only = parsed.getFileName();
        return parsed.getRoot() == null && parsed.getNameCount() == 1 && only != null && only.toString().equals(name) && !".".equals(name) && !"..".equals(name);
    }

    /**
     * Returns whether the name, as a whole and ignoring ASCII case, is one of the names the Win32 API keeps for devices ({@code CON}, {@code NUL}, {@code COM1}, ...), with the extra
     * names it keeps ({@code CONIN$}, {@code CONOUT$}, {@code CLOCK$}, {@code COM0}, {@code LPT0} and the superscript port digits). The JDK does not tell the names a platform keeps, so the
     * list is kept here, once.
     *
     * @param name the candidate name, or {@code null}
     * @return {@code true} when {@code name} is a reserved Win32 device name
     */
    public static boolean isReservedDeviceName(@Nullable String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        return RESERVED_DEVICES.contains(asciiUpperCase(name));
    }

    /** Upper case of the ASCII letters alone: the full rules of Unicode also turn the dotless i (U+0131) into {@code I}, which is another name. */
    private static String asciiUpperCase(String name) {
        char[] letters = name.toCharArray();
        for (int i = 0; i < letters.length; i++) {
            if (letters[i] >= 'a' && letters[i] <= 'z') {
                letters[i] = (char) (letters[i] - 'a' + 'A');
            }
        }
        return new String(letters);
    }

    /**
     * Returns whether one path part names a reserved device after trailing white space is cut and anything from the first dot or colon on is dropped ({@code nul.txt},
     * {@code COM1 .log}, {@code nul:stream}): the form in which Win32 reads a file name.
     *
     * @param segment the path segment to inspect, or {@code null}
     * @return {@code true} when {@code segment} resolves to a reserved device name
     */
    public static boolean isReservedSegment(@Nullable String segment) {
        if (segment == null || segment.isEmpty()) {
            return false;
        }
        String trimmed = segment.stripTrailing();
        int end = 0;
        while (end < trimmed.length() && trimmed.charAt(end) != '.' && trimmed.charAt(end) != ':') {
            end++;
        }
        return isReservedDeviceName(trimmed.substring(0, end).stripTrailing());
    }

    /**
     * Whether a character changes the direction text is shown in, so that a name reads as another one.
     *
     * @param c the code point
     * @return whether it is such a control
     */
    public static boolean isDirectionControl(int c) {
        return c == 0x061C || c == 0x200E || c == 0x200F || c >= 0x202A && c <= 0x202E || c >= 0x2066 && c <= 0x2069;
    }

    /**
     * The strict rule for one name of a strict portable path: not empty, not {@code .} or {@code ..}, no separator of any of the three platforms ({@code /}, {@code \}), no colon
     * (a drive, a stream), no Windows-forbidden character ({@code <}, {@code >}, {@code "}, {@code |}, {@code ?}, {@code *}), no control character (C0, DEL, C1), no text direction control,
     * no trailing dot or space, and not a reserved device name. The answer is the same on every operating system.
     */
    private static boolean isStrictName(String name) {
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c == '<' || c == '>' || c == '"' || c == '|' || c == '?' || c == '*'
                    || c < FIRST_PRINTABLE || c >= DELETE && c <= LAST_C1_CONTROL || isDirectionControl(c)) {
                return false;
            }
        }
        char last = name.charAt(name.length() - 1);
        return last != '.' && last != ' ' && !isReservedSegment(name);
    }

    /**
     * Returns whether the text is a relative path in the strict portable form: at most {@link #MAX_STRICT_PATH_LENGTH} characters, read by {@code /}, not starting with {@code /}, and every
     * part a strict name: not empty, {@code .} or {@code ..}, no backslash, colon, {@code < > " | ? *}, control character or text direction control, no trailing dot or space, not a reserved device name.
     * It is a form a contract fixes for a path that another program writes, not a path of this file system, so it is decided on the text.
     *
     * @param text the path text to validate, or {@code null}
     * @return {@code true} when {@code text} satisfies the strict portable relative path contract
     */
    public static boolean isStrictPortableRelative(@Nullable String text) {
        return strictPortableNames(text).isPresent();
    }

    /**
     * Returns the parts of a path that {@link #isStrictPortableRelative(String)} accepts, or empty when the text is not valid.
     *
     * @param text the path text to split and validate, or {@code null}
     * @return an {@link Optional} holding the validated path components, or empty when invalid
     */
    public static Optional<List<String>> strictPortableNames(@Nullable String text) {
        if (text == null || text.isEmpty() || text.length() > MAX_STRICT_PATH_LENGTH || text.charAt(0) == '/') {
            return Optional.empty();
        }
        List<String> names = PathText.components(text);
        for (String name : names) {
            if (!isStrictName(name)) {
                return Optional.empty();
            }
        }
        return Optional.of(names);
    }

    private static System.Logger log() {
        return System.getLogger(FileNames.class.getName());
    }
}
