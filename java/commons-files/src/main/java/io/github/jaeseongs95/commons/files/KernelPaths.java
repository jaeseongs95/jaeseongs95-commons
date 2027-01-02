// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Where a path lands as the operating system resolves it: one rule for every check that keys a file by the place it is in.
 *
 * <p>A POSIX kernel follows a path element by element, so in {@code a/link/../b} the {@code ..} climbs from where {@code link} leads; removing {@code link/..} as text
 * would name another place. Windows resolves {@code ..} as text before it follows anything, which the JDK asks of it here too. The same text would then name two places
 * depending on the system that reads it, so it is not handed to the file system as it was given: the names are followed one at a time here, and a {@code ..} climbs from where
 * the names before it lead, on every operating system. Another program may read the text first and write elsewhere; a caller that judges writes counts that place too.
 */
public final class KernelPaths {

    /** How many links one resolution follows before it gives up, as a POSIX kernel does (its {@code ELOOP} limit; 40 in Linux, path_resolution(7)). */
    private static final int LINK_LIMIT = 40;

    private KernelPaths() {
    }

    /**
     * Resolves the real path of the deepest existing ancestor with the unresolved tail appended, so a new file has a stable key too. Two spellings of one place ({@code ..}, a link,
     * another case on a case-insensitive file system) come out as the same path when the place exists. A relative path is read against the current folder, as the kernel reads it.
     *
     * <p>Whether {@code a/b/../c} is {@code a/c} when {@code a/b} does not exist is the file system's own rule (the JDK resolves it on one, and not on another), and a key made
     * by erasing it would call two places one that the file system calls two ({@link Files#isSameFile}). A {@code ..} that lies in the tail, below the deepest ancestor that
     * exists, therefore stays in the key as written.
     *
     * <p>An ancestor is looked for without following its last element: a link whose target does not exist is still there, and a write operation through it creates the target. Such a
     * link is followed to where it leads and the rest resolved from there. A link whose target cannot be read, a chain of more links than one resolution follows, an ancestor
     * whose real path cannot be read, or a name on the way that is there and that the file system will not look at (denied, a loop of links) gives a place this rule cannot name: the key then holds a {@code ..} ({@link #climbs}), which every check reads as no known place.
     *
     * @param given the path to resolve
     * @return the resolved physical path (containing {@code ..} when resolution could not be completed)
     */
    public static Path physical(Path given) {
        return physical(given.toAbsolutePath(), 0);
    }

    /**
     * Returns whether {@code key} holds a {@code ..} segment, indicating a step {@link #physical} could not resolve so the location is not known.
     *
     * @param key the path key returned by {@link #physical}
     * @return {@code true} when {@code key} contains a {@code ..} component
     */
    public static boolean climbs(Path key) {
        for (Path name : key) {
            if ("..".equals(name.toString())) {
                return true;
            }
        }
        return false;
    }

    private static Path physical(Path given, int links) {
        // A . names the place it is in on every file system, before a link and after it: dropping it changes nothing the file system resolves.
        Path path = withoutDots(given);
        int up = firstStepUp(path);
        if (up < 0) {
            return resolved(path, links);
        }
        // The names before the first parent segment lead somewhere; the parent segment climbs from there, whatever file system reads the path.
        Path root = Objects.requireNonNull(path.getRoot(), "root");
        Path head = up == 0 ? root : root.resolve(path.subpath(0, up));
        Path rest = path.getNameCount() == up + 1 ? null : path.subpath(up + 1, path.getNameCount());
        Path led = resolved(head, links);
        if (Files.exists(head) && !climbs(led)) {
            Path above = led.getParent() == null ? led : led.getParent();
            return physical(rest == null ? above : above.resolve(rest), links);
        }
        // The names before it do not all exist, or lead nowhere that can be read: a parent segment there stays as written, and the key says so.
        Path key = led;
        for (int index = up; index < path.getNameCount(); index++) {
            key = key.resolve(path.getName(index).toString());
        }
        return key;
    }

    private static int firstStepUp(Path path) {
        int index = 0;
        for (Path name : path) {
            if ("..".equals(name.toString())) {
                return index;
            }
            index++;
        }
        return -1;
    }

    /** The place of a path that holds no step up: the real path of its deepest existing ancestor with the tail appended. */
    private static Path resolved(Path path, int links) {
        Path existing = path;
        List<Path> tail = new ArrayList<>();
        while (existing != null && existing.getFileName() != null) {
            Presence presence = presence(existing);
            if (presence == Presence.UNREADABLE) {
                // A name that is there but that the file system will not look at (denied, a loop of links): where the path goes is not known, which is not the same as the name
                // not being there yet, and the tail below it is not put under its parent as if it were.
                return unknown(existing, tail);
            }
            if (presence == Presence.PRESENT) {
                break;
            }
            tail.addFirst(existing.getFileName());
            existing = existing.getParent();
        }
        if (existing == null || existing.getFileName() == null && presence(existing) != Presence.PRESENT) {
            return path;
        }
        try {
            if (!Files.exists(existing)) {
                // The ancestor is a link whose target is missing: the target is where the path goes.
                return dangling(existing, tail, links);
            }
            Path real = existing.toRealPath();
            for (Path name : tail) {
                real = real.resolve(name);
            }
            return real;
        } catch (IOException | UnsupportedOperationException | SecurityException unreadable) {
            log().log(System.Logger.Level.DEBUG, "The real path of a path cannot be read; its place is not known ({0})", unreadable.getClass().getSimpleName());
            return unknown(existing, tail);
        }
    }

    /** Whether a name is there, is not there, or cannot be told: only a name that is not there lets the path below it be a place that does not exist yet. */
    private enum Presence { PRESENT, ABSENT, UNREADABLE }

    private static Presence presence(Path path) {
        try {
            Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return Presence.PRESENT;
        } catch (NoSuchFileException | NotDirectoryException missing) {
            log().log(System.Logger.Level.DEBUG, "A name is not there ({0})", missing.getClass().getSimpleName());
            return Presence.ABSENT;
        } catch (IOException | SecurityException other) {
            // The JDK says "a name on the way is a file" in the words of the operating system, so the cause is asked of the folders instead of read from the message.
            log().log(System.Logger.Level.DEBUG, "A name cannot be looked at ({0})", other.getClass().getSimpleName());
            return underAFile(path) ? Presence.ABSENT : Presence.UNREADABLE;
        }
    }

    /** Whether the nearest ancestor that exists is not a folder (a file, followed through links): nothing can be below it. */
    private static boolean underAFile(Path path) {
        for (Path up = path.getParent(); up != null; up = up.getParent()) {
            try {
                return !Files.readAttributes(up, BasicFileAttributes.class).isDirectory();
            } catch (NoSuchFileException | NotDirectoryException gone) {
                log().log(System.Logger.Level.DEBUG, "An ancestor is not there; the one above it is looked at ({0})", gone.getClass().getSimpleName());
            } catch (IOException | SecurityException unreadable) {
                log().log(System.Logger.Level.DEBUG, "An ancestor cannot be looked at ({0})", unreadable.getClass().getSimpleName());
                return false;
            }
        }
        return false;
    }

    private static Path dangling(Path link, List<Path> tail, int links) throws IOException {
        if (links >= LINK_LIMIT || !Files.isSymbolicLink(link)) {
            // A junction, or another reparse point, whose target the JDK does not read; or a chain too long to follow.
            return unknown(link, tail);
        }
        Path target = Files.readSymbolicLink(link);
        Path next = Objects.requireNonNull(link.getParent(), "link parent").resolve(target);
        for (Path name : tail) {
            next = next.resolve(name);
        }
        return physical(next, links + 1);
    }

    /** A key with a {@code ..} in it that still names the path as written once the {@code ..} is resolved as text: {@code link/../link/tail}. */
    private static Path unknown(Path at, List<Path> tail) {
        Path key = at.getFileName() == null ? at.resolve("..") : at.resolve("..").resolve(at.getFileName());
        for (Path name : tail) {
            key = key.resolve(name);
        }
        return key;
    }

    private static Path withoutDots(Path path) {
        boolean dotted = false;
        for (Path name : path) {
            dotted |= ".".equals(name.toString());
        }
        if (!dotted) {
            return path;
        }
        Path result = Objects.requireNonNull(path.getRoot(), "root");
        for (Path name : path) {
            if (!".".equals(name.toString())) {
                result = result.resolve(name);
            }
        }
        return result;
    }

    private static System.Logger log() {
        return System.getLogger(KernelPaths.class.getName());
    }
}
