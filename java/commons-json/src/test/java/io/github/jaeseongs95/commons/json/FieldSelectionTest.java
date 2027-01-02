// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.veridger.adapter.junit5.VeridgerKind;

/** An answer is narrowed to the members that the paths name and to those that are always kept. */
@VeridgerKind("UNIT")
class FieldSelectionTest {
    private static final Predicate<String> ANY = path -> true;
    private static final FieldSelection.AlwaysKept NONE = (selected, object, root) -> List.of();
    /** The mark of a cut list at the top, and of a cut chain beside the chain wherever it is. */
    private static final FieldSelection.AlwaysKept MARKS = (selected, object, root) -> {
        List<String> names = new ArrayList<>();
        if (selected.contains("chain")) {
            names.add("chain_truncated");
        }
        if (root) {
            names.add("truncated");
        }
        return names;
    };

    private static Object narrowed(Object output, FieldSelection.AlwaysKept kept, String... paths) {
        return FieldSelection.parse(List.of(paths), ANY).project(output, Json.MAPPER, kept);
    }

    // TODO-CASE without a selection the answer is the very object that was given
    @Test
    void theWholeSelectionLeavesTheAnswerAsItIs() {
        Map<String, Object> answer = Map.of("id", "I-1");

        assertSame(answer, FieldSelection.whole().project(answer, Json.MAPPER, MARKS));
    }

    // TODO-CASE an empty list and an element that is not a text are refused with their own reasons
    @Test
    void anEmptyListAndAnElementThatIsNoTextAreRefused() {
        assertRefused(FieldSelectionException.Reason.EMPTY, "", List.of());
        assertRefused(FieldSelectionException.Reason.NOT_TEXT, "", Collections.singletonList(null));
        assertRefused(FieldSelectionException.Reason.NOT_TEXT, "", List.of(42));
    }

    // TODO-CASE a path that is not names joined by dots is refused whole, however long
    @ParameterizedTest
    @ValueSource(strings = {"", "1startsWithDigit", "a..b", ".a", "a.", "a b", "a-b", "a[0]"})
    void aPathOfAnotherFormIsRefused(String path) {
        assertRefused(FieldSelectionException.Reason.UNKNOWN, path, List.of("id", path));
    }

    // TODO-CASE a path that the answer cannot have is refused whole, without being cut
    @Test
    void anUnsupportedPathIsRefusedWhole() {
        String path = "nested." + "a".repeat(100_000);

        FieldSelectionException refused = assertThrows(FieldSelectionException.class, () -> FieldSelection.parse(List.of(path), "nested"::equals));

        assertEquals(FieldSelectionException.Reason.UNKNOWN, refused.reason());
        assertEquals(path, refused.path());
    }

    // TODO-CASE a parent selected with its child, in either order, keeps the whole parent
    @Test
    void aParentKeepsEverythingBelowItInEitherOrder() {
        Map<String, Object> answer = Map.of("id", "I-1", "nested", Map.of("child", "c", "other", 99));
        Map<String, Object> expected = Map.of("nested", Map.of("child", "c", "other", 99));

        assertEquals(expected, narrowed(answer, NONE, "nested.child", "nested"));
        assertEquals(expected, narrowed(answer, NONE, "nested", "nested.child"));
    }

    // TODO-CASE a path through an array narrows each element, and members that are always kept follow the selected ones
    @Test
    void anArrayIsNarrowedElementByElement() {
        Map<String, Object> answer = Map.of("items", List.of(Map.of("id", "I-1", "title", "First"), Map.of("id", "I-2", "title", "Second")), "truncated", true,
                "total", 2);

        assertEquals(Map.of("items", List.of(Map.of("id", "I-1"), Map.of("id", "I-2")), "truncated", true), narrowed(answer, MARKS, "items.id"));
        assertEquals(Map.of("items", List.of(Map.of("id", "I-1"))), narrowed(Map.of("items", List.of(Map.of("id", "I-1", "title", "Only"))), MARKS, "items.id"));
    }

    // TODO-CASE the members to keep are asked for at every narrowed object, with the selected names and whether it is the answer itself
    @Test
    void theMembersToKeepAreAskedForAtEveryLevel() {
        Map<String, Object> cut = Map.of("id", "D-1", "chain", List.of(Map.of("id", "D-2", "depth", 1)), "chain_truncated", true, "truncated", false);
        Map<String, Object> chain = Map.of("chain", List.of(Map.of("id", "D-2")), "chain_truncated", true);

        assertEquals(Map.of("details", List.of(chain)), narrowed(Map.of("details", List.of(cut)), MARKS, "details.chain.id"));
        assertEquals(Map.of("id", "D-1", "truncated", false), narrowed(cut, MARKS, "id"));
    }

    // TODO-CASE a null stays, a value that is no object becomes an empty one below a path, and a missing member is left out
    @Test
    void nullsScalarsAndMissingMembers() {
        Map<String, @Nullable Object> answer = new LinkedHashMap<>();
        answer.put("id", "I-1");
        answer.put("nested", null);
        answer.put("meta", "scalar-instead-of-object");
        Map<String, @Nullable Object> expected = new LinkedHashMap<>();
        expected.put("id", "I-1");
        expected.put("nested", null);
        expected.put("meta", Map.of());

        assertEquals(expected, narrowed(answer, NONE, "id", "optionalField", "nested.child", "meta.sub"));
    }

    // TODO-CASE a record is narrowed as the JSON object the mapper writes for it
    @Test
    void aRecordIsNarrowedAsItsJsonObject() {
        record Row(String id, String title) {
        }

        assertEquals(Map.of("title", "t"), narrowed(new Row("I-1", "t"), NONE, "title"));
    }

    // TODO-CASE a path of a hundred thousand names is read and applied without using up the stack
    @Test
    void aPathOfAHundredThousandNames() {
        String path = "free" + ".a".repeat(100_000);

        assertEquals(Map.of("free", Map.of("a", Map.of(), "b", 2)), narrowed(Map.of("free", Map.of("a", Map.of("c", 1), "b", 2)), NONE, path, "free.b"));
    }

    private static void assertRefused(FieldSelectionException.Reason reason, String path, List<?> paths) {
        FieldSelectionException refused = assertThrows(FieldSelectionException.class, () -> FieldSelection.parse(paths, ANY));

        assertEquals(reason, refused.reason());
        assertEquals(path, refused.path());
    }
}
