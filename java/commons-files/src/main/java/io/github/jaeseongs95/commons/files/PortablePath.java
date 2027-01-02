// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.PortablePathException.Reason;

/**
 * The one form of a path that is stored, keyed, digested, compared and sent: a path relative to a work folder, its names joined by {@code /}, whatever the operating system is.
 * The work folder itself is {@code .}. A {@link Path} is made only at the edge where a file system is really touched ({@link #resolveIn(Path)}); everything between uses the text.
 *
 * <p>The text is made from the names of a {@link Path} ({@code getName(i)}), never from {@code Path.toString()}, so no separator of the running platform is ever written or
 * replaced. A name may hold any character the file system allows (including a backslash on a file system where it is a letter); only the parts that would make the path mean
 * something else are refused: an empty part, {@code .} or {@code ..}, a path from a root of its own, and NUL. Whether a name is one that the file system of this machine takes is
 * asked when the path is turned back into a {@link Path}.
 *
 * <p>Equality and order are those of the text (UTF-16 code unit order of the {@code /} joined names, the same on every JDK and operating system); case is never folded here, because
 * whether two names differ by case only is a fact of a file system ({@link CaseSensitivity}).
 */
public final class PortablePath implements Comparable<PortablePath> {
    /** The work folder itself. */
    public static final PortablePath ROOT = new PortablePath(List.of());

    private static final String ROOT_TEXT = ".";
    private static final char SEPARATOR = '/';
    /** The parts that are no name, each with why. */
    private static final Map<String, Refusal> NO_NAMES = Map.of(
            "", new Refusal(Reason.EMPTY_PART, "A portable path has no empty part"),
            "..", new Refusal(Reason.ESCAPES_ROOT, "A portable path does not leave the work folder"),
            ".", new Refusal(Reason.DOT_PART, "A portable path has no . part"));

    /** The names, outermost first; empty for the work folder. */
    private final List<String> names;
    /** The {@code /} joined names, or {@code .} for the work folder. */
    private final String text;

    private PortablePath(List<String> names) {
        this.names = names;
        this.text = names.isEmpty() ? ROOT_TEXT : String.join("/", names);
    }

    /**
     * Returns the path component names from outermost to innermost; empty for {@link #ROOT}.
     *
     * @return the unmodifiable list of component names
     */
    public List<String> names() {
        return names;
    }

    /**
     * Returns the {@code /}-joined portable path text, or {@code .} for {@link #ROOT}.
     *
     * @return the portable path text
     */
    public String text() {
        return text;
    }

    /**
     * Parses a portable path text ({@code a/b/c}, or {@code .} for the work folder). The text is read by {@code /} only: a backslash is a letter here, so text written for another
     * platform has to be converted first ({@link PathText}).
     *
     * @param text the portable path text to parse
     * @return the parsed {@code PortablePath}
     * @throws PortablePathException when the text is empty, starts with {@code /}, or has an empty, {@code .} or {@code ..} part, or a NUL
     */
    public static PortablePath parse(String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            throw new PortablePathException(Reason.EMPTY, "A portable path is not empty");
        }
        if (ROOT_TEXT.equals(text)) {
            return ROOT;
        }
        if (text.charAt(0) == SEPARATOR) {
            throw new PortablePathException(Reason.ABSOLUTE, "A portable path is relative to the work folder: " + text);
        }
        List<String> parts = new ArrayList<>();
        for (String part : PathText.components(text)) {
            parts.add(checkedName(part));
        }
        return new PortablePath(List.copyOf(parts));
    }

    /**
     * Parses a portable path text like {@link #parse(String)}, returning empty instead of throwing on invalid syntax.
     *
     * @param text the portable path text to parse
     * @return the parsed {@code PortablePath}, or empty when {@code text} is invalid
     */
    public static Optional<PortablePath> tryParse(String text) {
        try {
            return Optional.of(parse(text));
        } catch (PortablePathException refused) {
            log().log(System.Logger.Level.TRACE, "Not a portable path ({0})", refused.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /**
     * Builds a portable path from the names of a relative {@link Path}. The path is normalized first ({@code a/./b}, {@code a/../b}); an empty path is the work folder.
     *
     * @param relative the relative host path to convert
     * @return the corresponding {@code PortablePath}
     * @throws PortablePathException when the path is absolute or still starts with {@code ..} after normalizing
     */
    public static PortablePath of(Path relative) {
        Objects.requireNonNull(relative, "relative");
        if (relative.getRoot() != null) {
            throw new PortablePathException(Reason.ABSOLUTE, "A portable path is relative to the work folder: " + relative);
        }
        Path normalized = relative.normalize();
        if (normalized.toString().isEmpty()) {
            return ROOT;
        }
        List<String> parts = new ArrayList<>(normalized.getNameCount());
        for (int i = 0; i < normalized.getNameCount(); i++) {
            parts.add(checkedName(normalized.getName(i).toString()));
        }
        return new PortablePath(List.copyOf(parts));
    }

    /**
     * Computes the portable path of {@code target} under {@code root}, lexically (neither is resolved on disk, so links are not followed).
     * Both paths are made absolute and normalized first.
     *
     * @param root the base work folder path
     * @param target the target path under {@code root}
     * @return the relative {@code PortablePath} from {@code root} to {@code target}
     * @throws PortablePathException with {@link Reason#OUTSIDE_ROOT} when {@code target} is not {@code root} or under it
     */
    public static PortablePath relativize(Path root, Path target) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(target, "target");
        Path base = root.toAbsolutePath().normalize();
        Path inside = target.toAbsolutePath().normalize();
        if (!inside.startsWith(base)) {
            throw new PortablePathException(Reason.OUTSIDE_ROOT, "Not under the work folder: " + target);
        }
        return of(base.relativize(inside));
    }

    /**
     * Resolves this portable path under {@code root}: each name is turned into a {@link Path} on its own and must be one name of {@code root}'s file system, so a text that this file system would read as
     * more than one name, as a drive or as a way up ({@code a\..\b} on Windows, {@code C:} on Windows) is refused, and the result is always {@code root} or under it.
     *
     * @param root the root folder path on the target file system
     * @return the resolved {@link Path} under {@code root}
     * @throws PortablePathException with {@link Reason#NOT_A_NAME_OF_THIS_FILE_SYSTEM} when a part is not a name of that file system
     */
    public Path resolveIn(Path root) {
        Objects.requireNonNull(root, "root");
        FileSystem fileSystem = root.getFileSystem();
        Path result = root;
        for (String name : names) {
            if (!FileNames.acceptedByFileSystem(fileSystem, name)) {
                throw new PortablePathException(Reason.NOT_A_NAME_OF_THIS_FILE_SYSTEM, "Not a name of this file system: " + describe(name));
            }
            result = result.resolve(fileSystem.getPath(name));
        }
        return result;
    }

    /**
     * Returns whether this portable path represents the work folder itself ({@link #ROOT}).
     *
     * @return {@code true} when this path has no components
     */
    public boolean isRoot() {
        return names.isEmpty();
    }

    /**
     * Returns this path with one more child name appended. The name is validated as a portable path component (no {@code /} or {@code \}, not empty, {@code .}, {@code ..}, or NUL).
     *
     * @param name the child entry name
     * @return the child {@code PortablePath}
     * @throws NullPointerException when {@code name} is {@code null}
     * @throws PortablePathException when {@code name} is not a valid portable component
     */
    public PortablePath child(String name) {
        Objects.requireNonNull(name, "name");
        if (name.indexOf(SEPARATOR) >= 0 || name.indexOf('\\') >= 0) {
            throw new PortablePathException(Reason.SEPARATOR_IN_NAME, "A name has no separator: " + describe(name));
        }
        List<String> longer = new ArrayList<>(names);
        longer.add(checkedName(name));
        return new PortablePath(List.copyOf(longer));
    }

    /**
     * Returns the parent folder, or empty for the work folder itself.
     *
     * @return the parent {@code PortablePath}, or empty when {@link #isRoot()}
     */
    public Optional<PortablePath> parent() {
        return names.isEmpty() ? Optional.empty() : Optional.of(new PortablePath(names.subList(0, names.size() - 1)));
    }

    /**
     * Returns the last name component, or empty for the work folder itself.
     *
     * @return the last component name, or empty when {@link #isRoot()}
     */
    public Optional<String> fileName() {
        return names.isEmpty() ? Optional.empty() : Optional.of(names.getLast());
    }

    /**
     * Returns whether {@code other} is this path or lies under it on whole names ({@code a/b} covers {@code a/b/c} and not {@code a/bc}). The work folder covers everything.
     *
     * @param other the path to test
     * @return {@code true} when this path covers {@code other}
     */
    public boolean covers(PortablePath other) {
        Objects.requireNonNull(other, "other");
        return other.names.size() >= names.size() && other.names.subList(0, names.size()).equals(names);
    }

    /**
     * Returns whether either path covers the other.
     *
     * @param other the path to compare with
     * @return {@code true} when this path covers {@code other} or {@code other} covers this path
     */
    public boolean overlaps(PortablePath other) {
        return covers(other) || other.covers(this);
    }

    private static String checkedName(String part) {
        Refusal refusal = NO_NAMES.get(part);
        if (refusal != null) {
            throw new PortablePathException(refusal.reason(), refusal.message());
        }
        if (part.indexOf('\0') >= 0) {
            throw new PortablePathException(Reason.NUL_CHARACTER, "A portable path has no NUL character");
        }
        return part;
    }

    private record Refusal(Reason reason, String message) {
    }

    /** A name as a message shows it: a name from outside can be of any length, so the message keeps its start without splitting a surrogate pair. */
    private static String describe(String name) {
        if (name.length() <= 64) {
            return name;
        }
        int end = Character.isHighSurrogate(name.charAt(63)) && Character.isLowSurrogate(name.charAt(64)) ? 63 : 64;
        return name.substring(0, end) + "...";
    }

    @Override
    public int compareTo(PortablePath other) {
        return text.compareTo(other.text);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof PortablePath that && text.equals(that.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    /** The {@code text()}. */
    @Override
    public String toString() {
        return text;
    }

    private static System.Logger log() {
        return System.getLogger(PortablePath.class.getName());
    }
}
