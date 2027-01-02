// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/** Rules of documents: their links lead somewhere and two languages say the same. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DocumentRules {

    private static final Pattern EXTERNAL = Pattern.compile("(?i)[a-z][a-z0-9+.-]*:");

    /** The anchor that GitHub gives a line, or a range of lines, of a file that it shows as text. */
    private static final Pattern LINES = Pattern.compile("L(\\d+)(?:-L(\\d+))?");

    /**
     * The relative links of Markdown documents that lead nowhere: to a file or folder that is not there, or to an anchor that no
     * heading of the target makes. Only a Markdown file has headings: an anchor on a link to a folder leads nowhere, and so does
     * one on a link to another file, unless it names lines that the file has ({@code #L12}, {@code #L12-L20}). Links with a
     * scheme, such as {@code https:} or {@code mailto:}, and links in code spans and code blocks are not checked.
     *
     * @param documents the Markdown files, at least one
     * @return one text per link, as {@code document: link (what)}
     * @throws IllegalArgumentException     when no document is given
     * @throws java.io.UncheckedIOException when a document cannot be read
     */
    public static List<String> brokenLinks(List<Path> documents) {
        Map<Path, Set<String>> anchors = new HashMap<>();
        List<String> broken = new ArrayList<>();
        for (Path document : SourceFiles.required(documents, "the list of documents")) {
            for (String link : Markdown.of(SourceFiles.read(document)).linksOutsideCodeSpans()) {
                if (EXTERNAL.matcher(link).lookingAt()) {
                    continue;
                }
                int hash = link.indexOf('#');
                String path = hash < 0 ? link : link.substring(0, hash);
                Path target = path.isEmpty() ? document : document.resolveSibling(path).normalize();
                if (!Files.exists(target)) {
                    broken.add(document + ": " + link + " (no such file)");
                } else if (hash >= 0 && Files.isDirectory(target)) {
                    broken.add(document + ": " + link + " (a folder has no heading)");
                } else if (hash >= 0 && Files.isRegularFile(target) && !target.toString().endsWith(".md")) {
                    Matcher lines = LINES.matcher(link.substring(hash + 1));
                    if (!lines.matches()) {
                        broken.add(document + ": " + link + " (only a Markdown file has headings)");
                    } else if (!hasLines(target, lines.group(1), lines.group(2))) {
                        broken.add(document + ": " + link + " (no such line)");
                    }
                } else if (hash >= 0 && Files.isRegularFile(target)) {
                    String anchor = URLDecoder.decode(link.substring(hash + 1).replace("+", "%2B"), StandardCharsets.UTF_8)
                            .toLowerCase(Locale.ROOT);
                    if (!anchors.computeIfAbsent(target, file -> Markdown.of(SourceFiles.read(file)).headingSlugs())
                            .contains(anchor)) {
                        broken.add(document + ": " + link + " (no such heading)");
                    }
                }
            }
        }
        return broken;
    }

    /** Whether the file has the lines from {@code first} to {@code last}, or the line {@code first} when {@code last} is null. */
    private static boolean hasLines(Path file, String first, @Nullable String last) {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // counted in the bytes, as a file that is linked to need not be text in UTF-8
        long count = 0;
        for (byte b : bytes) {
            if (b == '\n') {
                count++;
            }
        }
        if (bytes.length > 0 && bytes[bytes.length - 1] != '\n') {
            count++;
        }
        BigInteger from = new BigInteger(first);
        BigInteger to = last == null ? from : new BigInteger(last);
        return from.signum() > 0 && from.compareTo(to) <= 0 && to.compareTo(BigInteger.valueOf(count)) <= 0;
    }

    /**
     * What two documents in two languages do not have alike: the number of level-2 sections, the code spans (names, commands,
     * keys and values are not translated) and the code blocks.
     *
     * @param first  one document
     * @param second the other
     * @return one text per difference
     * @throws java.io.UncheckedIOException when a document cannot be read
     */
    public static List<String> languageDifferences(Path first, Path second) {
        Markdown one = Markdown.of(SourceFiles.read(first));
        Markdown two = Markdown.of(SourceFiles.read(second));
        String both = first + " and " + second + ": ";
        List<String> differences = new ArrayList<>();
        if (one.headings().size() != two.headings().size()) {
            differences.add(both + "sections " + one.headings().size() + " and " + two.headings().size());
        }
        if (!one.codeSpans().equals(two.codeSpans())) {
            differences.add(both + "code spans differ: " + one.codeSpans() + " and " + two.codeSpans());
        }
        if (!Objects.equals(one.fences(), two.fences())) {
            differences.add(both + "code blocks differ");
        }
        return differences;
    }
}
