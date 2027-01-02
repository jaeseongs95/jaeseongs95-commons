// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.process.ShellWords;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;

/**
 * A script that runs an executable jar ({@code java -jar}) with the arguments it is given, for a POSIX shell or for {@code cmd.exe}. A comment line of the script holds the marker
 * of the program that writes it, by which a later write tells its own script from a file of the user.
 *
 * @param kind           the shell the script is for
 * @param marker         the text that begins the comment line and marks the script as one of the writer
 * @param earlierMarkers markers that earlier writers used, whose scripts are replaced like one's own
 * @param description    what follows the marker in the comment line, one line
 * @param javaExecutable the Java program
 * @param jar            the jar it runs
 */
public record LauncherScript(Kind kind, String marker, List<String> earlierMarkers, String description, String javaExecutable, String jar) {

    /** The shell a script is for. */
    public enum Kind {
        /** {@code /bin/sh}. */
        POSIX,
        /** {@code cmd.exe}. */
        WINDOWS_CMD
    }

    /**
     * What a write left.
     *
     * @param path   the script
     * @param backup where the file that had the name was moved to, when it was not a script of the writer
     */
    public record Written(Path path, Optional<Path> backup) {
        /**
         * Checks the parts.
         *
         * @throws NullPointerException when a part is null
         */
        public Written {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(backup, "backup");
        }
    }

    /**
     * Checks and copies.
     *
     * @throws NullPointerException when a component is null
     * @throws IllegalArgumentException when a marker is blank, which every file would carry, or a marker or the description holds a NUL character or a line break
     */
    public LauncherScript {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(javaExecutable, "javaExecutable");
        Objects.requireNonNull(jar, "jar");
        requireOneLine(description);
        earlierMarkers = List.copyOf(earlierMarkers);
        requireMarker(marker);
        earlierMarkers.forEach(LauncherScript::requireMarker);
    }

    /**
     * The text of the script: lines end in a line feed for a POSIX shell and in a carriage return and a line feed for {@code cmd.exe}.
     * <p>
     * {@code cmd.exe} reads a script in the code page of its console, which differs between computers. A script with a path outside ASCII therefore selects UTF-8 for its run and
     * afterwards the code page that was there, and is written in UTF-8.
     *
     * @return the text
     * @throws IllegalArgumentException when a path holds a NUL character or a line break, or, for {@code cmd.exe}, a double quote
     */
    public String text() {
        return switch (kind) {
            case POSIX -> "#!/bin/sh\n"
                    + "# " + marker + ": " + description + "\n"
                    + "exec " + ShellWords.posix(javaExecutable) + " -jar " + ShellWords.posix(jar) + " \"$@\"\n";
            case WINDOWS_CMD -> "@echo off\r\n"
                    + "rem " + marker + ": " + description + "\r\n"
                    + (needsUtf8() ? inUtf8(batchRun()) : batchRun() + "exit /b %ERRORLEVEL%\r\n");
        };
    }

    private String batchRun() {
        return batchWord(javaExecutable) + " -jar " + batchWord(jar) + " %*\r\n";
    }

    /** The command between the change of the code page and the way back. What {@code chcp} says ends in the number, in some languages with a full stop after it. */
    private static String inUtf8(String run) {
        return "setlocal\r\n"
                + "for /f \"tokens=2 delims=:.\" %%p in ('chcp') do set \"LAUNCHER_CODE_PAGE=%%p\"\r\n"
                + "chcp 65001 >nul\r\n"
                + run
                + "set \"LAUNCHER_EXIT_CODE=%ERRORLEVEL%\"\r\n"
                + "chcp %LAUNCHER_CODE_PAGE% >nul\r\n"
                + "exit /b %LAUNCHER_EXIT_CODE%\r\n";
    }

    private boolean needsUtf8() {
        return kind == Kind.WINDOWS_CMD && !(isAscii(javaExecutable) && isAscii(jar));
    }

    private static boolean isAscii(String text) {
        return StandardCharsets.US_ASCII.newEncoder().canEncode(text);
    }

    /**
     * Writes the script in {@code folder} in one step, executable by everybody for a POSIX shell and private to its owner otherwise. A file of that name that carries none of the
     * markers is kept: it is moved to {@code <fileName>.backup}, or where that name is taken to {@code <fileName>.backup.1}, {@code .2} and so on. Nothing is changed when the
     * text cannot be written in the charset.
     *
     * @param folder           the folder, which is made when it is missing; a link or a junction on the way to it is refused
     * @param fileName         the name of the script
     * @param charset          the charset the shell reads the script in
     * @param maxExistingBytes the most bytes of a file of that name that are read to look for a marker; a larger file is refused
     * @return what was written
     * @throws IOException when the charset cannot say a character of the script, the file of that name cannot be read or is larger than the limit, or the script cannot be written
     * @throws IllegalArgumentException as {@link #text()}, or when a script for {@code cmd.exe} with a path outside ASCII is to be written in another charset than UTF-8
     */
    public Written write(Path folder, String fileName, Charset charset, int maxExistingBytes) throws IOException {
        Objects.requireNonNull(charset, "charset");
        PinnedDirectory.requireChildName(fileName);
        if (needsUtf8() && !charset.equals(StandardCharsets.UTF_8)) {
            throw new IllegalArgumentException("A batch file with a path outside ASCII is written in UTF-8, not in " + charset.name());
        }
        byte[] encoded = encoded(charset);
        Path absolute = folder.toAbsolutePath();
        PathGuards.requirePlainDirectories(absolute, false);
        Files.createDirectories(absolute);
        try (PinnedDirectory pinned = PinnedDirectory.open(absolute)) {
            Optional<Path> backup = Optional.empty();
            byte[] existing = readIfPresent(pinned, fileName, maxExistingBytes);
            if (existing != null && !isManaged(new String(existing, charset))) {
                backup = Optional.of(pinned.path().resolve(moveAside(pinned, fileName)));
            }
            // the shell script is executable from the moment it has its name
            pinned.writeAtomic(fileName,
                    kind == Kind.POSIX ? PinnedDirectory.NewFileMode.WORLD_EXECUTABLE : PinnedDirectory.NewFileMode.PRIVATE,
                    out -> out.write(encoded));
            return new Written(pinned.path().resolve(fileName), backup);
        }
    }

    /** {@link String#getBytes(Charset)} puts a question mark for what the charset cannot say, which would give the script another path. */
    private byte[] encoded(Charset charset) throws IOException {
        CharsetEncoder encoder = charset.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            ByteBuffer bytes = encoder.encode(CharBuffer.wrap(text()));
            byte[] encoded = new byte[bytes.remaining()];
            bytes.get(encoded);
            return encoded;
        } catch (CharacterCodingException unsayable) {
            throw new IOException("the script holds a character that " + charset.name() + " cannot write", unsayable);
        }
    }

    private static byte @Nullable [] readIfPresent(PinnedDirectory folder, String fileName, int maxBytes) throws IOException {
        try {
            return folder.readAllBytes(fileName, maxBytes);
        } catch (NoSuchFileException missing) {
            System.getLogger(LauncherScript.class.getName()).log(System.Logger.Level.TRACE, "No script yet ({0})", missing.getClass().getSimpleName());
            return null;
        }
    }

    private boolean isManaged(String content) {
        String comment = kind == Kind.POSIX ? "# " : "rem ";
        return content.contains(comment + marker) || earlierMarkers.stream().anyMatch(earlier -> content.contains(comment + earlier));
    }

    /** Moves the file to the first backup name that no file has, and returns that name. */
    private static String moveAside(PinnedDirectory folder, String fileName) throws IOException {
        String backup = fileName + ".backup";
        for (int number = 1; ; number++) {
            try {
                folder.moveWithin(fileName, backup, AtomicFiles.Existing.NOTHING);
                return backup;
            } catch (FileAlreadyExistsException taken) {
                System.getLogger(LauncherScript.class.getName()).log(System.Logger.Level.DEBUG, "The backup name is taken ({0})", taken.getClass().getSimpleName());
                backup = fileName + ".backup." + number;
            }
        }
    }

    /** One path in double quotes in a batch file, where a doubled percent sign stands for itself. */
    private static String batchWord(String value) {
        requireOneLine(value);
        if (value.indexOf('"') >= 0) {
            throw new IllegalArgumentException("batch wrapper path must not contain double quotes");
        }
        return "\"" + value.replace("%", "%%") + "\"";
    }

    private static void requireMarker(String marker) {
        requireOneLine(marker);
        if (marker.isBlank()) {
            throw new IllegalArgumentException("A marker is not blank");
        }
    }

    private static void requireOneLine(String text) {
        Objects.requireNonNull(text, "text");
        if (text.indexOf('\0') >= 0 || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("A line of a script holds no NUL character and no line break");
        }
    }
}
