// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * A Markdown text as documentation checks read it: lines outside fenced code blocks (prose), the fenced blocks, headings, pipe
 * tables, code spans and links. A code block is fenced with three or more {@code `} or {@code ~} and ends with a fence of the same
 * character that is at least as long.
 *
 * @param lines the lines of the text
 */
public record Markdown(List<String> lines) {

    private static final Pattern CODE_SPAN = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern LINK = Pattern.compile("]\\(([^)\\s]+)\\)");
    private static final Pattern INLINE_LINK = Pattern.compile("\\[([^]]+)]\\([^)]+\\)");
    private static final Pattern HTML_TAG = Pattern.compile("</?[^>]+>");

    /** Keeps a copy of the lines. */
    public Markdown {
        lines = List.copyOf(lines);
    }

    /**
     * The text of a document.
     *
     * @param text the Markdown
     * @return it as lines
     */
    public static Markdown of(String text) {
        return new Markdown(text.lines().toList());
    }

    private static final Pattern FENCE = Pattern.compile("^\\s*+(`{3,}+(?=[^`]*$)|~{3,}+)(.*)$");

    /** Which lines are fence lines, and which are inside a block. */
    private enum Kind { PROSE, FENCE_LINE, CODE }

    private List<Kind> kinds() {
        List<Kind> kinds = new ArrayList<>(lines.size());
        String open = null;
        for (String line : lines) {
            Matcher fence = FENCE.matcher(line);
            boolean matches = fence.matches();
            if (open == null) {
                if (matches) {
                    open = fence.group(1);
                    kinds.add(Kind.FENCE_LINE);
                } else {
                    kinds.add(Kind.PROSE);
                }
            } else if (matches && fence.group(1).startsWith(open) && fence.group(2).isBlank()) {
                open = null;
                kinds.add(Kind.FENCE_LINE);
            } else {
                kinds.add(Kind.CODE);
            }
        }
        return kinds;
    }

    /**
     * The whole text.
     *
     * @return the lines joined by newlines
     */
    public String text() {
        return String.join("\n", lines);
    }

    /**
     * The lines outside fenced code blocks; the fence lines are not among them.
     *
     * @return the prose
     */
    public List<String> prose() {
        List<Kind> kinds = kinds();
        List<String> prose = new ArrayList<>();
        for (int at = 0; at < lines.size(); at++) {
            if (kinds.get(at) == Kind.PROSE) {
                prose.add(lines.get(at));
            }
        }
        return prose;
    }

    /**
     * The content of every fenced code block, in order; a block that is never closed is not among them.
     *
     * @return the blocks
     */
    public List<List<String>> fences() {
        List<Kind> kinds = kinds();
        List<List<String>> blocks = new ArrayList<>();
        List<String> current = null;
        for (int at = 0; at < lines.size(); at++) {
            if (kinds.get(at) == Kind.FENCE_LINE) {
                if (current == null) {
                    current = new ArrayList<>();
                } else {
                    blocks.add(current);
                    current = null;
                }
            } else if (kinds.get(at) == Kind.CODE && current != null) {
                current.add(lines.get(at));
            }
        }
        return blocks;
    }

    /**
     * The texts of the level-2 headings ({@code ##}), outside code blocks.
     *
     * @return the headings
     */
    public List<String> headings() {
        String prefix = "## ";
        return prose().stream().filter(line -> line.startsWith(prefix)).map(line -> line.substring(prefix.length()).strip())
                .toList();
    }

    /**
     * The lines below the level-2 heading with this text, up to the next level-2 heading.
     *
     * @param heading the text of the heading
     * @return the part, empty when the heading is absent
     */
    public Markdown part(String heading) {
        List<String> part = new ArrayList<>();
        String wanted = "## " + heading;
        List<Kind> kinds = kinds();
        boolean collecting = false;
        for (int at = 0; at < lines.size(); at++) {
            String line = lines.get(at);
            if (kinds.get(at) == Kind.PROSE && line.startsWith("## ")) {
                collecting = wanted.equals(line.stripTrailing());
                continue;
            }
            if (collecting) {
                part.add(line);
            }
        }
        return new Markdown(part);
    }

    /**
     * The lines under each level-3 heading of this text: heading text, then the prose lines that are not blank (code
     * blocks are not part of it).
     *
     * @return the sections
     */
    public List<Subsection> subsections() {
        List<Subsection> sections = new ArrayList<>();
        String heading = null;
        List<String> body = new ArrayList<>();
        for (String line : prose()) {
            if (line.startsWith("### ")) {
                if (heading != null) {
                    sections.add(new Subsection(heading, List.copyOf(body)));
                }
                heading = line.substring(4).strip();
                body = new ArrayList<>();
            } else if (heading != null && !line.isBlank()) {
                body.add(line);
            }
        }
        if (heading != null) {
            sections.add(new Subsection(heading, List.copyOf(body)));
        }
        return sections;
    }

    /**
     * The non-blank prose lines before the first level-3 heading, such as the summary paragraph of a part.
     *
     * @return the lines
     */
    public List<String> lead() {
        List<String> lead = new ArrayList<>();
        for (String line : prose()) {
            if (line.startsWith("### ")) {
                break;
            }
            if (!line.isBlank()) {
                lead.add(line);
            }
        }
        return lead;
    }

    /**
     * The texts inside single backticks in the prose, without duplicates, in sorted order.
     *
     * @return the code spans
     */
    public Set<String> codeSpans() {
        Set<String> spans = new TreeSet<>();
        Matcher matcher = CODE_SPAN.matcher(String.join("\n", prose()));
        while (matcher.find()) {
            spans.add(matcher.group(1));
        }
        return spans;
    }

    /**
     * The targets of the links of the prose, without those inside code spans.
     *
     * @return the targets
     */
    public List<String> linksOutsideCodeSpans() {
        List<String> links = new ArrayList<>();
        for (String line : prose()) {
            String stripped = CODE_SPAN.matcher(line).replaceAll("");
            Matcher matcher = LINK.matcher(stripped);
            while (matcher.find()) {
                links.add(matcher.group(1));
            }
        }
        return links;
    }

    /**
     * The anchors that GitHub makes of the headings of levels 1 to 6 outside code blocks; a repeated one gets a number.
     *
     * @return the anchors
     */
    public Set<String> headingSlugs() {
        Map<String, Integer> counts = new HashMap<>();
        Set<String> slugs = new LinkedHashSet<>();
        for (String line : prose()) {
            String heading = extractAtxHeading(line);
            if (heading == null) {
                continue;
            }
            String base = githubSlug(heading);
            int seen = counts.getOrDefault(base, 0);
            counts.put(base, seen + 1);
            slugs.add(seen == 0 ? base : base + "-" + seen);
        }
        return Set.copyOf(slugs);
    }

    private static @Nullable String extractAtxHeading(String line) {
        int hashes = 0;
        while (hashes < line.length() && hashes < 6 && line.charAt(hashes) == '#') {
            hashes++;
        }
        if (hashes == 0 || hashes >= line.length() || !Character.isWhitespace(line.charAt(hashes))) {
            return null;
        }
        String body = line.substring(hashes).strip();
        int end = body.length();
        while (end > 0 && body.charAt(end - 1) == '#') {
            end--;
        }
        body = body.substring(0, end).strip();
        return body.isEmpty() ? null : body;
    }

    /**
     * The anchor that GitHub makes of a heading.
     *
     * @param heading the text of the heading
     * @return the anchor
     */
    public static String githubSlug(String heading) {
        String plain = INLINE_LINK.matcher(heading).replaceAll("$1");
        plain = HTML_TAG.matcher(plain.replace("`", "")).replaceAll("");
        String lowered = plain.strip().toLowerCase(Locale.ROOT);
        StringBuilder slug = new StringBuilder(lowered.length());
        for (int i = 0; i < lowered.length(); ) {
            int cp = lowered.codePointAt(i);
            if (cp == ' ') {
                slug.append('-');
            } else if (cp == '-' || cp == '_' || Character.isLetterOrDigit(cp)) {
                slug.appendCodePoint(cp);
            }
            i += Character.charCount(cp);
        }
        return slug.toString();
    }

    /**
     * The targets of the links of the prose.
     *
     * @return the targets
     */
    public List<String> links() {
        List<String> links = new ArrayList<>();
        Matcher matcher = LINK.matcher(String.join("\n", prose()));
        while (matcher.find()) {
            links.add(matcher.group(1));
        }
        return links;
    }

    /**
     * The pipe tables of the prose: a run of lines that start with a pipe; the second line is the separator.
     *
     * @return the tables
     */
    public List<Table> tables() {
        List<Table> tables = new ArrayList<>();
        List<String> run = new ArrayList<>();
        for (String line : prose()) {
            if (line.strip().startsWith("|")) {
                run.add(line);
            } else {
                addTable(tables, run);
                run = new ArrayList<>();
            }
        }
        addTable(tables, run);
        return tables;
    }

    private static void addTable(List<Table> tables, List<String> run) {
        if (run.size() >= 2) {
            tables.add(new Table(cells(run.getFirst()), run.stream().skip(2).map(Markdown::cells).toList()));
        }
    }

    /**
     * The cells of a table line as GitHub reads them: every pipe ends a cell, a code span included, unless it is escaped ({@code \|}),
     * which stands for a pipe in the cell.
     *
     * @param line a line of a table
     * @return its cells
     */
    public static List<String> cells(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        String text = line.strip();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i++);
            if (c == '\\' && i < text.length() && text.charAt(i) == '|') {
                cell.append(text.charAt(i++));
            } else if (c == '|') {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().strip());
        // the line starts and ends with a pipe: the pieces before the first and after the last one are empty
        return cells.subList(1, cells.size() - 1);
    }

    /**
     * Whether the text holds a Korean letter.
     *
     * @return whether it does
     */
    public boolean hasHangul() {
        return text().codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HANGUL);
    }

    /**
     * One level-3 section.
     *
     * @param heading its heading
     * @param body    the non-blank prose lines under it
     */
    public record Subsection(String heading, List<String> body) {
    }

    /**
     * A pipe table.
     *
     * @param header the header cells
     * @param rows   the cells of every row after the separator
     */
    public record Table(List<String> header, List<List<String>> rows) {

        /**
         * The first cell of the header.
         *
         * @return the cell
         */
        public String firstHeader() {
            return header.getFirst();
        }

        /**
         * The first cell of every row, without the surrounding backticks.
         *
         * @return the cells
         */
        public List<String> firstCellNames() {
            return rows.stream().map(row -> unwrap(row.getFirst())).toList();
        }

        /**
         * The row whose first cell is this name, in backticks or not.
         *
         * @param name the name
         * @return the row, or null
         */
        public @Nullable List<String> rowOf(String name) {
            return rows.stream().filter(row -> name.equals(unwrap(row.getFirst()))).findFirst().orElse(null);
        }

        private static String unwrap(String cell) {
            return cell.length() > 1 && cell.startsWith("`") && cell.endsWith("`") ? cell.substring(1, cell.length() - 1)
                    : cell;
        }
    }
}
