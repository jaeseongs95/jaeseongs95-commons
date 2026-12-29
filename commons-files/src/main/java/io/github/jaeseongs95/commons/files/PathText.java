// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Path text written for another platform than the one the program runs on, read as the text it is: the one entrance of such text. A locator declared for a target (URI,
 * drive path, UNC path, POSIX path), a path scope or a path as git writes it, and a portable relative path are spelled for any platform and must come
 * out the same on every host. {@link java.nio.file.Path} follows only the file system the program runs on (on Linux a {@code \} is a letter and a drive is a file name, on Windows
 * {@code /d/ws} is a path from the current drive's root and some characters are refused), so it cannot read them; text that names a place of this host's own file system is read with
 * {@code Path} everywhere else.
 *
 * <p>Nothing here asks the file system and nothing depends on the operating system: the same text gives the same answer on Windows, Linux and macOS. A symlink or a real-path
 * identity needs file system evidence, which this class does not have.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PathText {
    /** The syntax a text shows, read the same way on every host. */
    public enum Form {
        /** {@code scheme://rest}, other than a drive path such as {@code c://x}. */
        URI,
        /** {@code //server/share/...} or {@code \\server\share\...}, also the device forms {@code \\?\} and {@code \\.\}. */
        UNC,
        /** {@code C:/dir} or {@code C:\dir}. */
        DRIVE_ABSOLUTE,
        /** {@code C:} or {@code C:dir}: the current folder of a drive. */
        DRIVE_RELATIVE,
        /** {@code /dir}. */
        POSIX_ABSOLUTE,
        /** Anything else: {@code dir/file}, {@code ./x}, {@code ../x}. */
        RELATIVE
    }

    private static final Pattern URI = Pattern.compile("^([a-z][a-z0-9+.-]*://)(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DRIVE_START = Pattern.compile("^[a-z]:", Pattern.CASE_INSENSITIVE);
    private static final Pattern DRIVE_ALONE = Pattern.compile("^[a-z]:$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DRIVE_PREFIX = Pattern.compile("^[a-z]:.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern DRIVE_ROOT = Pattern.compile("^[a-z]:/$", Pattern.CASE_INSENSITIVE);
    private static final Pattern UPPER_DRIVE_PREFIX = Pattern.compile("^[A-Z]:.*");
    private static final Pattern REPEATED_SLASH = Pattern.compile("/+");
    private static final Pattern TRAILING_SLASH = Pattern.compile("/$");
    private static final Pattern SLASH = Pattern.compile("/");
    /** What follows the two slashes of a device path to a share: {@code ?/UNC} or {@code ./UNC}, empty names between them aside. */
    private static final Pattern DEVICE_SHARE = Pattern.compile("^/*[?.]/+UNC(?=/|$)", Pattern.CASE_INSENSITIVE);

    /**
     * How the text is written, read from its syntax alone: a backslash is a separator here (text of another platform), surrounding white space is not part of it.
     */
    public static Form classify(String text) {
        String trimmed = slashed(text.trim());
        if (URI.matcher(trimmed).matches() && !DRIVE_START.matcher(trimmed).find()) {
            return Form.URI;
        }
        if (trimmed.startsWith("//")) {
            return Form.UNC;
        }
        if (DRIVE_PREFIX.matcher(trimmed).matches()) {
            return trimmed.length() > 2 && trimmed.charAt(2) == '/' ? Form.DRIVE_ABSOLUTE : Form.DRIVE_RELATIVE;
        }
        return trimmed.startsWith("/") ? Form.POSIX_ABSOLUTE : Form.RELATIVE;
    }

    /** Whether the text names a place from a root of its own (a URI, a share, a drive's root or {@code /}), as opposed to one from where the reader stands. */
    public static boolean isAbsolute(String text) {
        Form form = classify(text);
        return form == Form.URI || form == Form.UNC || form == Form.DRIVE_ABSOLUTE || form == Form.POSIX_ABSOLUTE;
    }

    /**
     * Lexical only: a symlink or real-path identity needs file system evidence, not this. The locators are read by the syntax they show (URI, drive path, UNC path, POSIX path)
     * and the answer is the same on every host.
     */
    public static String canonicalLocator(String value) {
        String trimmed = slashed(value.trim());
        Matcher uri = URI.matcher(trimmed);
        if (uri.matches() && !DRIVE_START.matcher(trimmed).find()) {
            String rest = TRAILING_SLASH.matcher(REPEATED_SLASH.matcher(uri.group(2)).replaceAll("/")).replaceAll("");
            return uri.group(1).toLowerCase(Locale.ROOT) + rest;
        }
        String text = trimmed.startsWith("//") ? "//" + REPEATED_SLASH.matcher(trimmed.substring(2)).replaceAll("/") : REPEATED_SLASH.matcher(trimmed).replaceAll("/");
        String normalized;
        if (DRIVE_ALONE.matcher(text).matches()) {
            normalized = text;
        } else {
            boolean drive = DRIVE_PREFIX.matcher(text).matches();
            normalized = drive || text.startsWith("//") ? normalizeDriveOrShare(text, drive) : normalizePosix(text);
        }
        String driveLower = UPPER_DRIVE_PREFIX.matcher(normalized).matches() ? Character.toLowerCase(normalized.charAt(0)) + normalized.substring(1) : normalized;
        // The root of a drive keeps its slash: without it the text is "c:", the current folder of the drive, which is another place.
        boolean trailingSlash = driveLower.endsWith("/") && !DRIVE_ROOT.matcher(driveLower).matches();
        String stripped = trailingSlash ? driveLower.substring(0, driveLower.length() - 1) : driveLower;
        return stripped.isEmpty() ? "/" : stripped;
    }

    private static String normalizePosix(String text) {
        boolean absolute = text.startsWith("/");
        boolean trailing = text.endsWith("/");
        String joined = String.join("/", collapse(List.of(SLASH.split(text)), absolute));
        String path = joined.isEmpty() && !absolute ? "." : joined;
        if (!path.isEmpty() && trailing && !"/".equals(path)) {
            path += "/";
        }
        return (absolute ? "/" : "") + path;
    }

    private static String normalizeDriveOrShare(String text, boolean drive) {
        boolean unc = text.startsWith("//");
        String driveText = drive ? text.substring(0, 2) : "";
        String rest = unc ? text.substring(2) : text.substring(driveText.length());
        boolean absolute = unc || rest.startsWith("/");
        boolean trailing = rest.endsWith("/");
        String path = unc ? normalizeShare(rest) : String.join("/", collapse(List.of(SLASH.split(rest)), absolute));
        String out = (unc ? "//" : driveText) + (absolute && !unc ? "/" : "") + (path.isEmpty() && !absolute ? "." : path);
        return trailing && !out.endsWith("/") ? out + "/" : out;
    }

    /**
     * What follows the two leading slashes. The server and the share (of a {@code //?/UNC/} or {@code //./UNC/} device path: the four parts up to the share) are the root, which
     * no {@code ..} climbs out of; only what lies below them is collapsed.
     */
    private static String normalizeShare(String rest) {
        List<String> parts = SLASH.splitAsStream(rest).filter(part -> !part.isEmpty()).toList();
        boolean deviceShare = DEVICE_SHARE.matcher(rest).find();
        int rootLength = Math.min(parts.size(), deviceShare ? 4 : 2);
        ArrayList<String> path = new ArrayList<>(parts.subList(0, rootLength));
        path.addAll(collapse(parts.subList(rootLength, parts.size()), true));
        return String.join("/", path);
    }

    private static List<String> collapse(List<String> parts, boolean rooted) {
        ArrayList<String> stack = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!stack.isEmpty() && !"..".equals(stack.getLast())) {
                    stack.removeLast();
                } else if (!rooted) {
                    stack.add("..");
                }
            } else {
                stack.add(part);
            }
        }
        return stack;
    }

    /** The text with every backslash read as a separator: a scope is a pattern over repository paths, which git writes with {@code /}, on every platform. */
    public static String slashed(String text) {
        return text.replace('\\', '/');
    }

    /**
     * The path of this host's own file system as {@code /} text: the root (a drive, a share, {@code /}) without its trailing separators, then the names (read with
     * {@code getName(i)}) each after a {@code /}; a root alone keeps one {@code /}, a relative path has no leading one. Neither the case nor the file system is consulted.
     * The root's separators are converted too, so {@code C:\}, {@code \\server\share\} and {@code /} come out as {@code C:/}, {@code //server/share} and {@code /}. The
     * result is the same whichever platform made the path, but the path is not made lexically absolute or normalized here.
     */
    public static String slashed(Path path) {
        Path root = path.getRoot();
        StringBuilder out = new StringBuilder();
        if (root != null) {
            String rootText = slashed(root.toString());
            int end = rootText.length();
            while (end > 0 && rootText.charAt(end - 1) == '/') {
                end--;
            }
            out.append(rootText, 0, end);
        }
        for (int i = 0; i < path.getNameCount(); i++) {
            if (root != null || i > 0) {
                out.append('/');
            }
            out.append(path.getName(i));
        }
        if (root != null && path.getNameCount() == 0) {
            out.append('/');
        }
        return out.toString();
    }

    /**
     * The {@code /} text ({@link #slashed(Path)}) of an absolute path that a Windows machine wrote with its own separators ({@code C:\work\a.txt}, {@code \\server\share\a.txt}), which
     * is what {@code Path.toString()} gave there. For reading stored text that may hold such a spelling where the {@code /} text is wanted. A text that is not such a spelling (a Unix path
     * starts with {@code /}, and a name of a Unix path may hold a backslash as a letter) is returned as it is. So the text of a Unix machine is never changed.
     */
    public static String fromWindowsSpelling(String text) {
        boolean drive = text.length() >= 3 && text.charAt(0) < 128 && Character.isLetter(text.charAt(0)) && text.charAt(1) == ':' && text.charAt(2) == '\\';
        boolean share = text.startsWith("\\\\");
        return drive || share ? slashed(text) : text;
    }

    /**
     * Whether the path of this host's own file system starts at a share of the network (a UNC path, also as a device path, in either slash): its root is two separators and a
     * server. The root is read by this file system, not by the first characters of the text: where the file system has no shares, {@code //x} is an ordinary path of the one root
     * and this is false, and where it has them, {@code \\server\share} and {@code //server/share} both are shares.
     */
    public static boolean hasNetworkRoot(Path path) {
        Path root = path.getRoot();
        return root != null && classify(slashed(root)) == Form.UNC;
    }

    /** Whether the portable text holds a backslash (a separator of another platform, which a portable path must not carry). */
    public static boolean hasBackslash(String text) {
        return text.indexOf('\\') >= 0;
    }

    /** The components of a portable path, read by {@code /}; an empty component (a doubled or trailing slash) is kept, where {@link java.nio.file.Path} would drop it. */
    public static List<String> components(String portable) {
        return List.of(portable.split("/", -1));
    }

    /** The text before the last {@code /} of a portable path; empty when it has none. */
    public static Optional<String> above(String portable) {
        int slash = portable.lastIndexOf('/');
        return slash < 0 ? Optional.empty() : Optional.of(portable.substring(0, slash));
    }

    /** The folders a relative portable path lies under, the outermost first ({@code a/b/c} gives {@code a} and {@code a/b}). */
    public static List<String> ancestors(String portable) {
        List<String> found = new ArrayList<>();
        for (int at = portable.indexOf('/'); at > 0; at = portable.indexOf('/', at + 1)) {
            found.add(portable.substring(0, at));
        }
        return found;
    }

    /** Whether two portable paths (no trailing slash) are the same or one lies under the other, on whole components. */
    public static boolean overlaps(String first, String second) {
        return first.equals(second) || first.startsWith(second + "/") || second.startsWith(first + "/");
    }
}
