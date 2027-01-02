// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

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
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Rules of documents: their links lead somewhere and two languages say the same. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DocumentRules {

    private static final Pattern EXTERNAL = Pattern.compile("(?i)[a-z][a-z0-9+.-]*:");

    /**
     * The relative links of Markdown documents that lead nowhere: to a file or folder that is not there, or to an anchor that no
     * heading of the target makes. An anchor on a link to a folder leads nowhere, as a folder has no heading. Links with a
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
                } else if (hash >= 0 && Files.isRegularFile(target) && target.toString().endsWith(".md")) {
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
