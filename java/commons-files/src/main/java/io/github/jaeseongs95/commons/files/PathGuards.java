// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Serial;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Checks of paths that do not follow links, so that symbolic links and reparse points (including Windows directory junctions, reported with {@link BasicFileAttributes#isOther()}) are
 * refused alike before reading, writing or changing permissions, and the one check of a path that a person gave ({@link #userPath(String)}).
 */
public final class PathGuards {

    /** A drive of Windows as the first segment of a path ({@code C:}); a colon anywhere else names a data stream. */
    private static final Pattern DRIVE = Pattern.compile("^[A-Za-z]:$");

    /** The prefix {@code \??\} that Windows passes through as a path of the object manager, in any mix of separators. */
    private static final Pattern OBJECT_MANAGER_PREFIX = Pattern.compile("^[\\\\/]\\?\\?(?:[\\\\/]|$)");

    /** A control character, a white space or a byte order mark at the start or the end of a path, whatever a language takes for white space. */
    private static final String EDGE_CHARACTER = "[\\x00-\\x20\\x7F-\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]";
    private static final Pattern EDGE = Pattern.compile(EDGE_CHARACTER + "\\z|\\A" + EDGE_CHARACTER);

    private static final int READ_BUFFER = 8192;

    private PathGuards() {
    }

    /** The refusal of a symbolic link or a reparse point, for a caller that has to tell it from a failure to look. */
    public static final class LinkException extends FileSystemException {
        @Serial
        private static final long serialVersionUID = 1L;

        LinkException(Path link) {
            super(link.toString(), null, "symbolic link or reparse point");
        }
    }

    /**
     * What tells one file from another while both are looked at. The JDK gives none on some volumes (Windows), so the caller supplies what its platform gives; {@code null} means the file
     * cannot be told from another, and a read that needs the identity refuses it.
     */
    @FunctionalInterface
    public interface FileKeys {
        /**
         * Returns the identity of the plain file at {@code file}.
         *
         * @param file the file
         * @param attributes its attributes, read without following links
         * @return the identity, or {@code null}
         * @throws IOException when it cannot be read
         */
        @Nullable Object of(Path file, BasicFileAttributes attributes) throws IOException;
    }

    /**
     * Returns the normalized path of {@code raw}, a path that a person gave, relative when it was given relative (the caller decides what it is relative to). It is refused when its text is
     * ({@link #requireSafeText}), when it is a UNC or device path after normalization, or when a {@code ..} in it steps back over a link, a reparse point or a file. Normalizing drops
     * {@code link/..} from the path, so no later check could see that link, while the file system may have gone to the parent of what the link names. The links that stay in the path are not
     * looked at here: see {@link #requirePlainDirectories}.
     *
     * @param raw the text a person gave
     * @return the normalized path
     * @throws InvalidPathException when the path is refused
     */
    public static Path userPath(@Nullable String raw) {
        String text = requireSafeText(raw);
        Path given = Path.of(text);
        requireUsable(text, given);
        return given.normalize();
    }

    /**
     * {@link #userPath(String)} for a path that is relative to {@code folder} when it was given relative.
     *
     * @param folder the folder a relative path is below
     * @param raw the text a person gave
     * @return the normalized path, absolute as the folder is
     * @throws InvalidPathException when the path is refused
     */
    public static Path userPath(Path folder, @Nullable String raw) {
        String text = requireSafeText(raw);
        Path given = folder.resolve(Path.of(text));
        requireUsable(text, given);
        return given.normalize();
    }

    private static void requireUsable(String text, Path given) {
        try {
            requirePlainStepsBack(given);
        } catch (IOException refused) {
            InvalidPathException invalid = new InvalidPathException(text, "steps back over a link, a file or an unreadable folder");
            invalid.initCause(refused);
            throw invalid;
        }
        Path normalized = given.toAbsolutePath().normalize();
        Path root = normalized.getRoot();
        if (root != null && isUncOrDevicePrefix(root.toString())) {
            throw new InvalidPathException(text, "UNC or device path");
        }
        for (int i = 0; i < normalized.getNameCount(); i++) {
            if (FileNames.isReservedSegment(normalized.getName(i).toString())) {
                throw new InvalidPathException(text, "device name");
            }
        }
    }

    /**
     * Checks the text of a path (or of a pattern of paths) that a person gave and gives it back. It is refused when it is blank, starts or ends with white space or a control character
     * (which one program would cut and another keep), holds a NUL or a character that changes the direction of text, is a UNC or device path (two leading separators in any mix, or the
     * prefix {@code \??\}), is relative to the current directory of a drive ({@code C:foo}), or names a device or an alternate data stream (a colon anywhere but in the drive of the first
     * segment) in any segment.
     *
     * @param raw the text a person gave
     * @return {@code raw}
     * @throws InvalidPathException when the text is refused
     */
    public static String requireSafeText(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidPathException(String.valueOf(raw), "blank path");
        }
        if (raw.indexOf('\0') >= 0) {
            throw new InvalidPathException(raw, "Nul character not allowed");
        }
        if (raw.chars().anyMatch(FileNames::isDirectionControl)) {
            throw new InvalidPathException(raw, "text direction control");
        }
        if (EDGE.matcher(raw).find()) {
            throw new InvalidPathException(raw, "white space or a control character at the start or the end");
        }
        if (isUncOrDevicePrefix(raw) || OBJECT_MANAGER_PREFIX.matcher(raw).find()) {
            throw new InvalidPathException(raw, "UNC or device path");
        }
        if (isDriveRelative(raw)) {
            throw new InvalidPathException(raw, "path relative to the current directory of a drive");
        }
        String[] segments = raw.split("[\\\\/]+");
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            if (FileNames.isReservedSegment(segment)) {
                throw new InvalidPathException(raw, "device name");
            }
            if (segment.indexOf(':') >= 0 && !(i == 0 && DRIVE.matcher(segment).matches())) {
                throw new InvalidPathException(raw, "alternate data stream");
            }
        }
        return raw;
    }

    /**
     * Requires every segment that a {@code ..} of {@code path} steps back over to be a plain directory, or not there: the check to make before a path is normalized. The links that stay in
     * the path are not looked at.
     *
     * @param path the path
     * @throws IOException when a segment stepped back over is a link or a file, or cannot be read
     */
    public static void requirePlainStepsBack(Path path) throws IOException {
        Path absolute = path.toAbsolutePath();
        Path current = absolute.getRoot();
        for (Path segment : absolute) {
            String name = segment.toString();
            if ("..".equals(name)) {
                current = stepBack(current);
            } else if (!".".equals(name)) {
                current = current == null ? segment : current.resolve(segment);
            }
        }
    }

    /** The parent of {@code folder}, or the root itself for a root. */
    private static @Nullable Path stepBack(@Nullable Path folder) throws IOException {
        if (folder == null || folder.getParent() == null) {
            return folder;
        }
        Optional<BasicFileAttributes> attributes = readPlainIfPresent(folder);
        if (attributes.isPresent() && !attributes.orElseThrow().isDirectory()) {
            throw new FileSystemException(folder.toString(), null, "not a directory");
        }
        return folder.getParent();
    }

    /**
     * Returns whether {@code raw} starts with a drive letter and a colon that no separator follows ({@code C:}, {@code c:foo}).
     *
     * @param raw the text
     * @return {@code true} for a path relative to the current directory of a drive
     */
    public static boolean isDriveRelative(String raw) {
        return raw.length() >= 2 && raw.charAt(1) == ':' && isAsciiLetter(raw.charAt(0)) && (raw.length() == 2 || !isSeparator(raw.charAt(2)));
    }

    private static boolean isUncOrDevicePrefix(String text) {
        return text.length() >= 2 && isSeparator(text.charAt(0)) && isSeparator(text.charAt(1));
    }

    private static boolean isSeparator(char c) {
        return c == '\\' || c == '/';
    }

    private static boolean isAsciiLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /**
     * Requires every segment of {@code directory}, from its root down to itself, to be a plain directory: never a symbolic link, a reparse point or another kind of file. A segment that does
     * not exist is refused when {@code requireExisting}, else it is taken as to be created. The path is walked as given, not normalized first: a {@code ..} steps back only over a segment
     * already found to be a plain directory (or missing), so it means the same here as in the file system.
     *
     * @param directory the directory
     * @param requireExisting whether a missing segment is refused
     * @throws NoSuchFileException when a segment is missing and must exist
     * @throws IOException when a segment is a link, is no directory or cannot be read
     */
    public static void requirePlainDirectories(Path directory, boolean requireExisting) throws IOException {
        Path absolute = directory.toAbsolutePath();
        Path root = absolute.getRoot();
        Path current = root;
        for (int i = 0; i < absolute.getNameCount(); i++) {
            Path segment = absolute.getName(i);
            String name = segment.toString();
            if (".".equals(name)) {
                continue;
            }
            if ("..".equals(name)) {
                // the segment stepped back over was checked to be a plain directory: its parent is the lexical one
                Path parent = current == null ? null : current.getParent();
                current = parent == null ? root : parent;
                continue;
            }
            current = current == null ? segment : current.resolve(segment);
            Optional<BasicFileAttributes> attributes = readPlainIfPresent(current);
            if (attributes.isEmpty()) {
                if (requireExisting) {
                    throw new NoSuchFileException(current.toString());
                }
                continue;
            }
            if (!attributes.orElseThrow().isDirectory()) {
                throw new FileSystemException(current.toString(), null, "not a directory");
            }
        }
    }

    /**
     * Returns whether attributes read without following links are those of a symbolic link or a reparse point: a Windows junction reads as a folder and as "other" at once.
     *
     * @param attributes the attributes
     * @return {@code true} for a link or a reparse point
     */
    public static boolean isLinkOrReparse(BasicFileAttributes attributes) {
        return attributes.isSymbolicLink() || attributes.isOther();
    }

    /**
     * Reads attributes without following links and refuses symbolic links and reparse points.
     *
     * @param path the path
     * @return the attributes
     * @throws LinkException when the path is a link
     * @throws IOException when the attributes cannot be read
     */
    public static BasicFileAttributes requireNotLink(Path path) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (isLinkOrReparse(attributes)) {
            throw new LinkException(path);
        }
        return attributes;
    }

    /**
     * {@link #requireNotLink} for a path that may not be there.
     *
     * @param path the path
     * @return the attributes, or empty when nothing is there
     * @throws IOException when the path is a link or cannot be read
     */
    public static Optional<BasicFileAttributes> readPlainIfPresent(Path path) throws IOException {
        try {
            return Optional.of(requireNotLink(path));
        } catch (NoSuchFileException missing) {
            System.getLogger(PathGuards.class.getName()).log(System.Logger.Level.TRACE, "Nothing at a path ({0})", missing.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /**
     * Returns the attributes of what stands at {@code path}, empty only when it is known that nothing is there: the path or a folder above it is missing, or a file stands where a folder above
     * it belongs (which some systems report as another failure than a missing path). Every other failure is thrown: a path that cannot be read is not a free one.
     *
     * @param path the path
     * @param options the link options of the read
     * @return the attributes, or empty
     * @throws IOException when the path cannot be read
     */
    public static Optional<BasicFileAttributes> attributesIfPresent(Path path, LinkOption... options) throws IOException {
        try {
            return Optional.of(Files.readAttributes(path, BasicFileAttributes.class, options));
        } catch (NoSuchFileException missing) {
            System.getLogger(PathGuards.class.getName()).log(System.Logger.Level.TRACE, "Nothing at a path ({0})", missing.getClass().getSimpleName());
            return Optional.empty();
        } catch (IOException unreadable) {
            Path folder = path.toAbsolutePath().getParent();
            if (folder == null || attributesIfPresent(folder).filter(BasicFileAttributes::isDirectory).isPresent()) {
                throw unreadable;
            }
            return Optional.empty();
        }
    }

    /**
     * Returns whether {@code path} is in {@code folder} or is it, once the links of both are followed ({@link #followed}). The nearest folder that is there is compared as the file system
     * compares files ({@link Files#isSameFile}), so another spelling of it on a volume that folds names is the same folder; what is still missing below it is compared by name.
     *
     * @param path the path
     * @param folder the folder
     * @return {@code true} when the path leads into the folder
     * @throws IOException when a part of a path cannot be looked at, or is a link that leads nowhere
     */
    public static boolean leadsInto(Path path, Path folder) throws IOException {
        Path target = followed(path);
        Path named = followed(folder);
        Path there = named;
        while (there != null && attributesIfPresent(there, LinkOption.NOFOLLOW_LINKS).isEmpty()) {
            there = there.getParent();
        }
        if (there == null) {
            return target.startsWith(named);
        }
        Path missing = there.relativize(named);
        for (Path above = target; above != null; above = above.getParent()) {
            if (attributesIfPresent(above, LinkOption.NOFOLLOW_LINKS).isPresent() && Files.isSameFile(there, above)
                    && (there.equals(named) || above.relativize(target).startsWith(missing))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns where {@code path} leads once its links are followed. What is not there yet is taken below the real path of the nearest folder that is, because it would be made there.
     *
     * @param path the path
     * @return the path it leads to
     * @throws IOException when a part of the path cannot be looked at, or is a link that leads nowhere
     */
    public static Path followed(Path path) throws IOException {
        Path there = path.toAbsolutePath().normalize();
        Path missing = there.getFileSystem().getPath("");
        while (attributesIfPresent(there, LinkOption.NOFOLLOW_LINKS).isEmpty()) {
            Path parent = there.getParent();
            if (parent == null) {
                return there.resolve(missing);
            }
            missing = Objects.requireNonNull(there.getFileName(), "name").resolve(missing);
            there = parent;
        }
        return there.toRealPath().resolve(missing).normalize();
    }

    /**
     * Requires {@code path} to be an existing plain directory.
     *
     * @param path the path
     * @return its attributes
     * @throws IOException when it is a link, is no directory or cannot be read
     */
    public static BasicFileAttributes requirePlainDirectory(Path path) throws IOException {
        BasicFileAttributes attributes = requireNotLink(path);
        if (!attributes.isDirectory()) {
            throw new FileSystemException(path.toString(), null, "not a directory");
        }
        return attributes;
    }

    /**
     * Requires every existing folder above {@code path} to be a plain directory ({@link #requirePlainDirectories}); a path that ends in {@code ..} or {@code .} is checked as the folder it
     * names.
     *
     * @param path the path
     * @throws IOException when a folder above it is a link, is no directory or cannot be read
     */
    public static void requireNoLinkAncestors(Path path) throws IOException {
        Path absolute = path.toAbsolutePath();
        Path last = absolute.getFileName();
        boolean dots = last != null && (".".equals(last.toString()) || "..".equals(last.toString()));
        Path parent = dots ? absolute : absolute.getParent();
        if (parent != null) {
            requirePlainDirectories(parent, false);
        }
    }

    /**
     * Returns the bytes of the plain file at {@code path}, at most {@code maxBytes}. Every folder above it must be a plain folder, the file is opened without following a link, and the folders
     * and the file are looked at again once it is open: they must still be plain and {@code keys} must give the file the same identity, so a file or folder swapped between a check and the
     * read never gives the bytes of another file.
     *
     * @param path the file
     * @param maxBytes the most bytes to read
     * @param keys what tells one file from another
     * @return the bytes
     * @throws IllegalArgumentException when {@code maxBytes} is negative
     * @throws NoSuchFileException when there is no file
     * @throws IOException when the file is a link or no regular file, is larger than {@code maxBytes}, changed while it was opened, has no identity or cannot be read
     */
    public static byte[] readPlainFile(Path path, int maxBytes, FileKeys keys) throws IOException {
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must not be negative");
        }
        Object checked = PlainFile.inspect(path, keys).key();
        try (SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            if (!checked.equals(PlainFile.inspect(path, keys).key())) {
                throw new FileSystemException(path.toString(), null, "changed while it was opened");
            }
            ByteBuffer buffer = ByteBuffer.allocate(READ_BUFFER);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            long total = 0;
            while (channel.read(buffer) >= 0) {
                buffer.flip();
                total += buffer.remaining();
                if (total > maxBytes) {
                    throw new FileSystemException(path.toString(), null, "larger than " + maxBytes + " bytes");
                }
                out.write(buffer.array(), 0, buffer.remaining());
                buffer.clear();
            }
            return out.toByteArray();
        }
    }
}
