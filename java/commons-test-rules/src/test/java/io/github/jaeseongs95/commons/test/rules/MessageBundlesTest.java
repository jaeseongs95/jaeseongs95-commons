// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rules of message bundles. */
@VeridgerKind("UNIT")
class MessageBundlesTest {

    // TODO-CASE keys that one language lacks are reported
    @Test
    void bothLanguagesHaveTheSameKeys(@TempDir Path dir) throws IOException {
        Map<String, String> english = MessageBundles.load(Files.writeString(dir.resolve("en.properties"), "a.b=A\na.c=C\n"));
        Map<String, String> korean = MessageBundles.load(Files.writeString(dir.resolve("ko.properties"), "a.b=가\na.d=라\n"));

        assertThat(korean).containsEntry("a.b", "가");
        assertThat(MessageBundles.keyDifferences(english, korean))
                .containsExactly("a.c: only in the first", "a.d: only in the second");
        assertThatThrownBy(() -> MessageBundles.keyDifferences(Map.of(), korean)).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE quotes are doubled exactly in the sentences that have arguments
    @Test
    void quotesAreWrittenAsTheyAreRead() {
        assertThat(MessageBundles.quoteProblems(Map.of("a", "it's", "b", "it''s {0}", "c", "plain", "d", "no ''x''",
                "e", "it's {0}"))).containsExactly("d=no ''x''", "e=it's {0}");
        assertThatThrownBy(() -> MessageBundles.quoteProblems(Map.of())).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE numbers, codes and further names differ between the languages
    @Test
    void bothLanguagesNameTheSameThings() {
        Map<String, String> english = Map.of("same", "at most 30 in ACTIVE by tool_get", "number", "at most 30",
                "code", "is ACTIVE", "name", "use tool_get", "alone", "99");
        Map<String, String> korean = Map.of("same", "tool_get ACTIVE 30", "number", "최대 40", "code", "OPEN 상태",
                "name", "tool_list 사용");

        assertThat(MessageBundles.tokenDifferences(english, korean, Pattern.compile("tool_\\w+")))
                .hasSize(3).noneMatch(difference -> difference.startsWith("same ") || difference.startsWith("alone "));
        assertThatThrownBy(() -> MessageBundles.tokenDifferences(english, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a key that no source names is an orphan; a comment names nothing and a built key counts by its prefix
    @Test
    void aKeyThatNoSourceNamesIsFound(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("A.java"), """
                class A {
                    String a = "page.title";
                    String b = "state." + name;
                    // "java.comment"
                    /* "java.block" */
                }
                """);
        Files.writeString(dir.resolve("b.tsx"), """
                const url = "https://example.org"; t("script.used"); t(`kind.${k}`);
                // t("script.comment")
                """);
        Set<String> keys = Set.of("page.title", "state.open", "script.used", "kind.a", "code.KIND.A", "java.comment",
                "java.block", "script.comment");

        assertThat(MessageBundles.orphanKeys(keys, List.of(dir), Set.of("code.KIND")))
                .containsExactly("java.block", "java.comment", "script.comment");
        assertThatThrownBy(() -> MessageBundles.orphanKeys(Set.of(), List.of(dir), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MessageBundles.orphanKeys(keys, List.of(), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
