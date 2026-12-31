// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;

/**
 * The one place a test makes a link to a folder or a file, so that a scenario that needs a link runs on every operating system, and the one place that starts an external program
 * to make one.
 *
 * <p>A symbolic link is made with {@link Files#createSymbolicLink}. A machine that does not allow it (Windows without the privilege or developer mode, a file system with no
 * symbolic links) ends the test with an explicit assumption that names the reason, never by passing with nothing asserted. A <em>directory</em> link has one more way: where
 * the symbolic link is refused, a junction (an NTFS directory alias that needs no privilege) is made with {@code mklink /J}, because the JDK has no call that makes one. That
 * program is started here and nowhere else, with a deadline, and only after the JDK call failed; on a machine where it cannot be started (every machine but Windows) the test
 * ends with the assumption. The same scenario therefore runs with a symbolic link on Linux and macOS and with whichever link the Windows account may make.
 */
public final class LinkFixtures {
    private LinkFixtures() {
    }

    /** Which kind of link {@link #directoryLink(Path, Path)} made. */
    public enum Kind {
        /** A file system symbolic link. */
        SYMBOLIC_LINK,
        /** An NTFS directory junction. */
        JUNCTION
    }

    private static final long MKLINK_SECONDS = 30;

    /**
     * Makes {@code link} an alias of the existing folder {@code target}: a symbolic link, or, where that is refused, a junction. Ends the test (assumption) when neither can be made.
     *
     * @param link path of the directory link to create
     * @param target existing target directory
     * @return the kind that was made
     * @throws IOException if link creation fails due to an unexpected I/O error
     */
    public static Kind directoryLink(Path link, Path target) throws IOException {
        requireFolder(target);
        IOException refused = trySymbolicLink(link, target);
        if (refused == null) {
            return Kind.SYMBOLIC_LINK;
        }
        String junctionFailure = tryJunction(link, target, true);
        if (junctionFailure == null) {
            return Kind.JUNCTION;
        }
        Assumptions.abort("this machine makes no link to a folder: symbolic link refused (" + refused.getClass().getSimpleName() + ": " + refused.getMessage() + "), junction: "
                + junctionFailure);
        throw new IllegalStateException("unreachable");
    }

    /**
     * Makes {@code link} a symbolic link to {@code target} (a file or a folder, which need not exist: a dangling link is a legitimate fixture). Ends the test (assumption) when this
     * machine does not allow symbolic links.
     *
     * @param link path of the symbolic link to create
     * @param target target path of the symbolic link
     * @return {@code link}
     * @throws IOException if creating the symbolic link fails due to an unexpected I/O error
     */
    public static Path symbolicLink(Path link, Path target) throws IOException {
        IOException refused = trySymbolicLink(link, target);
        if (refused != null) {
            Assumptions.abort("this machine makes no symbolic link: " + refused.getClass().getSimpleName() + ": " + refused.getMessage());
        }
        return link;
    }

    /**
     * Makes {@code link} a junction to the existing folder {@code target}, for a scenario about a junction itself (an NTFS reparse point that is not a symbolic link, which only
     * Windows makes). Ends the test (assumption) where none can be made, with the reason.
     *
     * @param link path of the junction to create
     * @param target existing target directory
     * @return {@code link}
     * @throws IOException if creating the junction fails due to an unexpected I/O error
     */
    public static Path junction(Path link, Path target) throws IOException {
        requireFolder(target);
        String failure = tryJunction(link, target, true);
        if (failure != null) {
            Assumptions.abort("this machine makes no junction (an NTFS reparse point only Windows makes): " + failure);
        }
        return link;
    }

    /**
     * Makes {@code link} a link to a folder that need not exist (a link to a folder that is gone, or one link of a loop): a symbolic link, or, where that is refused, a junction,
     * which may name a missing folder too. Ends the test (assumption) when neither can be made.
     *
     * @param link path of the directory link to create
     * @param target target directory path, which need not exist
     * @throws IOException if creating the link fails due to an unexpected I/O error
     */
    public static void danglingDirectoryLink(Path link, Path target) throws IOException {
        IOException refused = trySymbolicLink(link, target);
        if (refused == null) {
            return;
        }
        String junctionFailure = tryJunction(link, target, false);
        if (junctionFailure != null) {
            Assumptions.abort("this machine makes no link to a folder: symbolic link refused (" + refused.getClass().getSimpleName() + ": " + refused.getMessage()
                    + "), junction: " + junctionFailure);
        }
    }

    /** A target that is no folder is a mistake of the test itself: skipping the test would hide it. */
    private static void requireFolder(Path target) {
        if (!Files.isDirectory(target)) {
            throw new IllegalArgumentException("The target of the link is not an existing folder: " + target);
        }
    }

    /**
     * Whether the path is a link of either kind (a symbolic link, or a junction or other reparse point that the JDK reports as {@code other}), without following it.
     *
     * @param path the path to inspect without following links
     * @return {@code true} if {@code path} is a symbolic link or other reparse point
     * @throws IOException if reading attributes of {@code path} fails
     */
    public static boolean isLink(Path path) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attributes.isSymbolicLink() || attributes.isOther();
    }

    /** Returns the refusal when the symbolic link is not allowed here; a mistake of the test itself (the link exists, its folder is missing) is thrown. */
    private static @Nullable IOException trySymbolicLink(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
            return null;
        } catch (FileAlreadyExistsException | NoSuchFileException | NotDirectoryException mistake) {
            throw mistake;
        } catch (FileSystemException | UnsupportedOperationException refused) {
            return refused instanceof IOException io ? io : new IOException(refused);
        }
    }

    /** Makes a junction; returns why it could not be made, or {@code null} when it was. {@code leads}: the junction must lead to a folder (otherwise it only has to exist). */
    private static @Nullable String tryJunction(Path link, Path target, boolean leads) throws IOException {
        String linkText = requireSafeJunctionPath("link", Objects.requireNonNull(link, "link"));
        String targetText = requireSafeJunctionPath("target", Objects.requireNonNull(target, "target"));
        Path output = Files.createTempFile("mklink-", ".out");
        try {
            Process process;
            try {
                // mklink is a command of cmd.exe, not a program of its own, and the JDK has no call for a junction: this is the one place of the tests that needs it.
                // Both paths travel through environment variables expanded via delayed expansion (/v:on) so cmd.exe never interprets metacharacters (&, |, ^, %VAR%) in them.
                ProcessBuilder builder = new ProcessBuilder("cmd.exe", "/d", "/v:on", "/c", "mklink", "/J", "\"!COMMONS_LINK!\"", "\"!COMMONS_TARGET!\"")
                        .redirectErrorStream(true).redirectOutput(output.toFile());
                Map<String, String> environment = builder.environment();
                environment.keySet().removeIf(key -> key.equalsIgnoreCase("COMMONS_LINK") || key.equalsIgnoreCase("COMMONS_TARGET"));
                environment.put("COMMONS_LINK", linkText);
                environment.put("COMMONS_TARGET", targetText);
                process = builder.start();
            } catch (IOException notStartable) {
                return "cmd.exe cannot be started (" + notStartable.getMessage() + ")";
            }
            try {
                if (!process.waitFor(MKLINK_SECONDS, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    return "mklink did not end in " + MKLINK_SECONDS + " seconds";
                }
            } catch (InterruptedException interrupted) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
                return "interrupted while mklink ran";
            }
            boolean made = leads ? Files.isDirectory(link) : Files.exists(link, LinkOption.NOFOLLOW_LINKS);
            if (process.exitValue() != 0 || !made) {
                return "mklink /J exited " + process.exitValue() + ": " + nativeCharset().decode(ByteBuffer.wrap(Files.readAllBytes(output))).toString().strip();
            }
            return null;
        } finally {
            Files.deleteIfExists(output);
        }
    }

    static String requireSafeJunctionPath(String role, Path path) {
        String text = path.toAbsolutePath().toString();
        if (text.indexOf('"') >= 0 || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("The junction " + role + " path contains a disallowed character: " + text);
        }
        return text;
    }

    /** The program's console output is in the code page of the machine ({@code native.encoding}), not in UTF-8. */
    private static Charset nativeCharset() {
        String name = System.getProperty("native.encoding");
        if (name != null && Charset.isSupported(name)) {
            return Charset.forName(name);
        }
        return Charset.defaultCharset();
    }
}
