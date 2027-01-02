// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The reading of Markdown and the rules of documents. */
@VeridgerKind("UNIT")
class DocumentRulesTest {

    // TODO-CASE a block is closed only by a fence of its character that is long enough, for backticks and tildes
    @Test
    void tildeAndLongFencesAreBlocks() {
        Markdown text = Markdown.of("""
                ## One
                ~~~
                ## not a heading
                ```
                [not](a-link.md)
                ~~~
                ````md
                ```
                ## not a heading either
                ````
                ## Two
                """);

        assertThat(text.headings()).containsExactly("One", "Two");
        assertThat(text.links()).isEmpty();
        assertThat(text.fences()).containsExactly(List.of("## not a heading", "```", "[not](a-link.md)"),
                List.of("```", "## not a heading either"));
        assertThat(text.part("One").lines()).contains("## not a heading");
    }

    // TODO-CASE anchors are made as GitHub makes them and repeated headings are numbered
    @Test
    void anchorsAreThoseOfGitHub() {
        assertThat(Markdown.githubSlug("Upgrading & Breaking Changes")).isEqualTo("upgrading--breaking-changes");
        assertThat(Markdown.of("# Security\n## Security\n## 설치 방법\n").headingSlugs())
                .containsExactlyInAnyOrder("security", "security-1", "설치-방법");
    }

    // TODO-CASE a link to a missing file or heading is found; web links and code are not followed
    @Test
    void brokenLinksAreFound(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("other.md"), "# 설치 방법\n## A+B\n");
        Path document = Files.writeString(dir.resolve("doc.md"), """
                # Top
                [ok](other.md) [anchor](other.md#%EC%84%A4%EC%B9%98-%EB%B0%A9%EB%B2%95) [self](#top) [plus](other.md#ab)
                [web](https://example.org/x) [mail](mailto:a@example.org) `[code](gone.md)`
                [file](gone.md) [heading](other.md#gone) [own](#nothing)
                """);

        assertThat(DocumentRules.brokenLinks(List.of(document))).containsExactly(
                document + ": gone.md (no such file)", document + ": other.md#gone (no such heading)",
                document + ": #nothing (no such heading)");
        assertThatThrownBy(() -> DocumentRules.brokenLinks(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE an anchor on a link to a folder is broken, and the link to the folder alone is not
    @Test
    void anAnchorOnAFolderIsBroken(@TempDir Path dir) throws IOException {
        Files.createDirectory(dir.resolve("guides"));
        Path document = Files.writeString(dir.resolve("doc.md"), "[folder](guides) [anchor](guides#setup) [slash](guides/#setup)\n");

        assertThat(DocumentRules.brokenLinks(List.of(document))).containsExactly(
                document + ": guides#setup (a folder has no heading)", document + ": guides/#setup (a folder has no heading)");
    }

    // TODO-CASE two languages with other sections, names or code are reported
    @Test
    void bothLanguagesSayTheSame(@TempDir Path dir) throws IOException {
        Path english = Files.writeString(dir.resolve("a.md"), "## Use\n`run` it\n```\nrun\n```\n");
        Path korean = Files.writeString(dir.resolve("a.ko.md"), "## 사용\n`run` 실행\n```\nrun\n```\n");
        Path other = Files.writeString(dir.resolve("b.md"), "## 하나\n## 둘\n`stop`\n```\nstop\n```\n");

        assertThat(DocumentRules.languageDifferences(english, korean)).isEmpty();
        assertThat(DocumentRules.languageDifferences(english, other)).hasSize(3);
    }
}
