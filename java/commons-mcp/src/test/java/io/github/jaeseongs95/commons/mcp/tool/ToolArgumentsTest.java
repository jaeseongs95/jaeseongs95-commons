// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.github.jaeseongs95.commons.mcp.schema.ChoiceSlot;
import io.github.jaeseongs95.commons.mcp.schema.SlotPath;
import io.github.jaeseongs95.commons.mcp.tool.ToolArguments.Issue;
import io.github.jaeseongs95.commons.mcp.tool.ToolArguments.Kind;
import java.io.IOException;
import java.io.Serial;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Unit tests covering parameter validation, Jackson error mapping, polymorphic type-id errors, closed-set choice
 * checks, and reflective exception unwrapping of {@link ToolArguments} and {@link SlotWalk}.
 */
@VeridgerKind("UNIT")
class ToolArgumentsTest {

    private final JsonMapper bootMapper = JsonMapper.builder().build();

    public enum Color {
        RED, GREEN, BLUE
    }

    public record StrictItem(String label, @Nullable Integer count, @JsonIgnore @Nullable String secret) {
    }

    public record PositiveBox(int value) {
        public PositiveBox {
            if (value <= 0) {
                throw new IllegalArgumentException("value must be positive");
            }
        }
    }

    public record NestedChoiceRecord(
            @Choice(from = Color.class) String color,
            @Code String severity) {
    }

    public record NestedListChoice(
            @Choice(from = Color.class) List<@Nullable String> tags,
            @Choice(from = Color.class) @Nullable String primary) {
    }

    public record FailingAccessorRecord(@Choice(from = Color.class) String color) {
        @Override
        public String color() {
            throw new IllegalStateException("accessor exploded");
        }
    }

    public static final class NonRecordVariant implements TaggedVariant {
        @JsonProperty("note")
        public @Nullable String note;
    }

    public static class ExtendedChoiceAdapter {

        public List<@Nullable Object> call(
                @Nullable NestedListChoice nestedList,
                @Nullable List<TaggedVariant> variants,
                @Nullable TaggedVariant singleVariant,
                @Nullable FailingAccessorRecord failing) {
            return Arrays.asList(nestedList, variants, singleVariant, failing);
        }
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = VariantA.class, name = "alpha"),
        @JsonSubTypes.Type(value = VariantB.class, name = "beta"),
        @JsonSubTypes.Type(value = NonRecordVariant.class, name = "gamma_class")
    })
    public sealed interface TaggedVariant permits VariantA, VariantB, NonRecordVariant {
    }

    public record VariantA(String name) implements TaggedVariant {
    }

    public record VariantB(int size, @Choice(from = Color.class) @Nullable String accent) implements TaggedVariant {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind")
    public interface UntaggedVariant {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "op")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = CodedOp.class, name = "coded"),
        @JsonSubTypes.Type(value = ChosenOp.class, name = "chosen"),
        @JsonSubTypes.Type(value = PlainOp.class, name = "plain")
    })
    public sealed interface SharedKeyOp permits CodedOp, ChosenOp, PlainOp {
    }

    /** A variant whose kind is a common code. */
    public record CodedOp(@Code String kind) implements SharedKeyOp {
    }

    /** A variant whose kind is a value of a closed set. */
    public record ChosenOp(@Choice(from = Color.class) String kind) implements SharedKeyOp {
    }

    /** A variant whose kind is free text. */
    public record PlainOp(String kind) implements SharedKeyOp {
    }

    public static class SharedKeyAdapter {

        public List<@Nullable Object> call(@Nullable List<SharedKeyOp> ops,
                @Nullable SharedKeyOp single) {
            return Arrays.asList(ops, single);
        }
    }

    /** Components with a wire name of their own, and one whose annotation names none. */
    public record RenamedChoices(
            @JsonProperty("main_color") @Choice(from = Color.class) String mainColor,
            @JsonProperty(required = true) @Choice(from = Color.class) String second) {
    }

    /** A union whose type key has the default name of Jackson. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME)
    @JsonSubTypes(@JsonSubTypes.Type(value = DefaultKeyVariant.class, name = "only"))
    public sealed interface DefaultKeyUnion permits DefaultKeyVariant {
    }

    public record DefaultKeyVariant(@Choice(from = Color.class) String color) implements DefaultKeyUnion {
    }

    public static class WireNameAdapter {

        public List<@Nullable Object> call(@Nullable RenamedChoices renamed,
                @Nullable DefaultKeyUnion union) {
            return Arrays.asList(renamed, union);
        }
    }

    public static class SampleAdapter {

        public List<@Nullable Object> bindArgs(
                @Required String title,
                @Nullable Integer count,
                @Nullable List<StrictItem> items,
                @Nullable PositiveBox box,
                @Nullable TaggedVariant variant,
                @Nullable UntaggedVariant untagged,
                @Choice(from = Color.class) @Nullable String color,
                @Choice(from = Color.class) @Nullable List<String> colors,
                @Nullable NestedChoiceRecord recordWithChoice,
                @Nullable List<NestedChoiceRecord> recordsWithChoice,
                @Nullable String unannotated) {
            return Arrays.asList(title, count, items, box, variant, untagged, color, colors, recordWithChoice,
                    recordsWithChoice, unannotated);
        }

        public String optionalOnly(@Nullable String note) {
            return note == null ? "none" : note;
        }

        public String failRuntime() {
            throw new IllegalArgumentException("boom runtime");
        }

        public String failError() {
            throw new AssertionError("boom error");
        }

        public String failChecked() throws IOException {
            throw new IOException("boom checked");
        }
    }

    public static class EmptyChoiceAdapter {

        public String emptyChoice(
                @Choice(from = Color.class, only = "BLUE", exclude = "BLUE")
                String status) {
            return status;
        }
    }

    private static final class PrivateMethodHost {

        private String secretMethod(String text) {
            return text;
        }
    }

    private Binding sampleBind() throws NoSuchMethodException {
        return bind("sample_bind", new SampleAdapter(), sampleBindMethod());
    }

    private static Method sampleBindMethod() throws NoSuchMethodException {
        return SampleAdapter.class.getMethod("bindArgs", String.class, Integer.class, List.class, PositiveBox.class, TaggedVariant.class,
                UntaggedVariant.class, String.class, List.class, NestedChoiceRecord.class, List.class, String.class);
    }

    private Binding extendedChoices() throws NoSuchMethodException {
        return bind("extended_choices", new ExtendedChoiceAdapter(),
                ExtendedChoiceAdapter.class.getMethod("call", NestedListChoice.class, List.class, TaggedVariant.class, FailingAccessorRecord.class));
    }

    private static Method sharedKeysMethod() throws NoSuchMethodException {
        return SharedKeyAdapter.class.getMethod("call", List.class, SharedKeyOp.class);
    }

    private Binding wireNames() throws NoSuchMethodException {
        return bind("wire_names", new WireNameAdapter(), WireNameAdapter.class.getMethod("call", RenamedChoices.class, DefaultKeyUnion.class));
    }

    private Binding supertypes() throws NoSuchMethodException {
        return bind("supertypes", new SupertypeAdapter(), SupertypeAdapter.class.getMethod("call", List.class, Shape.class));
    }

    // TODO-CASE null arguments default to empty map, response options are ignored, and unknown keys are reported sorted
    @Test
    @DisplayName("null arguments default to empty map, response options are ignored, and unknown keys are reported sorted")
    void nullArgumentsResponseOptionsAndUnknownKeys() throws NoSuchMethodException {
        Binding optional = bind("sample_optional", new SampleAdapter(), SampleAdapter.class.getMethod("optionalOnly", String.class));
        Binding main = sampleBind();

        assertThat(optional.call(null)).isEqualTo("none");
        assertThat(optional.call(Map.of("fields", List.of("a"), "structured_only", true),
                Set.of("fields", "structured_only"))).isEqualTo("none");

        assertThatThrownBy(() -> main.call(Map.of("zeta", 1, "alpha", 2, "fields", List.of("x")), Set.of("fields")))
                .isInstanceOfSatisfying(Refused.class, ex -> {
                    assertThat(ex.getCause()).isNull();
                    assertThat(ex.issues()).containsExactly(
                            issue("alpha", Kind.UNKNOWN_ARGUMENT, List.of(), List.of()),
                            issue("zeta", Kind.UNKNOWN_ARGUMENT, List.of(), List.of()),
                            issue("title", Kind.REQUIRED, List.of(), List.of()));
                });
    }

    // TODO-CASE structured arguments reject JSON strings while scalar String accepts text, and null array elements report indexed REQUIRED
    @Test
    @DisplayName("structured arguments reject JSON strings while scalar String accepts text, and null array elements report indexed REQUIRED")
    void structuredStringRejectionAndNullArrayElements() throws NoSuchMethodException {
        Binding main = sampleBind();

        assertThat(main.call(Map.of("title", "null"))).isEqualTo(
                Arrays.asList("null", null, null, null, null, null, null, null, null, null, null));
        assertThat(main.call(Map.of("title", "ok", "items", List.of(Map.of("label", "a", "count", 1)),
                "box", Map.of("value", 3)))).isEqualTo(
                Arrays.asList("ok", null, List.of(new StrictItem("a", 1, null)), new PositiveBox(3), null, null, null,
                        null, null, null, null));

        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "items", "[{\"label\":\"a\"}]")))
                .isInstanceOfSatisfying(Refused.class, ex -> {
                    assertThat(ex.getCause()).isNull();
                    assertThat(ex.issues()).singleElement().satisfies(issue -> {
                        assertThat(issue.path()).isEqualTo("items");
                        assertThat(issue.kind()).isEqualTo(Kind.WRONG_TYPE);
                        assertThat(args(issue)).containsExactly("List");
                    });
                });

        List<@Nullable Object> withNull = Arrays.asList(Map.of("label", "first", "count", 1), null);
        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "items", withNull)))
                .isInstanceOfSatisfying(Refused.class, ex ->
                        assertThat(ex.issues()).singleElement().satisfies(issue -> {
                        assertThat(issue.path()).isEqualTo("items[1]");
                        assertThat(issue.kind()).isEqualTo(Kind.REQUIRED);
                    }));
    }

    // TODO-CASE Jackson binding failures map unknown properties, ignored properties, type mismatches, polymorphic type IDs, and instantiation errors
    @Test
    @DisplayName("Jackson binding failures map unknown properties, ignored properties, type mismatches, polymorphic type IDs, and instantiation errors")
    void jacksonErrorMappingAndNestedPaths() throws NoSuchMethodException {
        Binding main = sampleBind();

        // Unknown property inside nested list item -> PropertyBindingException -> UNKNOWN_ARGUMENT at items[0].extra
        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "items", List.of(Map.of("label", "x", "extra", 1)))))
                .isInstanceOfSatisfying(Refused.class, ex -> {
                    assertThat(ex.getCause()).isInstanceOf(JacksonException.class);
                    assertThat(ex.issues()).singleElement().satisfies(issue -> {
                        assertThat(issue.path()).isEqualTo("items[0].extra");
                        assertThat(issue.kind()).isEqualTo(Kind.UNKNOWN_ARGUMENT);
                    });
                });

        // @JsonIgnore property -> FAIL_ON_IGNORED_PROPERTIES -> PropertyBindingException -> UNKNOWN_ARGUMENT
        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "items", List.of(Map.of("label", "x", "secret", "s")))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).singleElement()
                        .satisfies(issue -> {
                            assertThat(issue.path()).isEqualTo("items[0].secret");
                            assertThat(issue.kind()).isEqualTo(Kind.UNKNOWN_ARGUMENT);
                        }));

        // A float or a text where an Integer is expected -> MismatchedInputException -> WRONG_TYPE with Integer
        for (Object count : List.of(1.5, "1")) {
            assertThatThrownBy(() -> main.call(Map.of("title", "ok", "items", List.of(Map.of("label", "x", "count", count)))))
                    .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).singleElement()
                            .satisfies(issue -> {
                                assertThat(issue.path()).isEqualTo("items[0].count");
                                assertThat(issue.kind()).isEqualTo(Kind.WRONG_TYPE);
                                assertThat(args(issue)).containsExactly("Integer");
                            }));
        }

        // Polymorphic @JsonTypeInfo + @JsonSubTypes missing discriminator -> REQUIRED at variant.kind
        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "variant", Map.of("name", "a"))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).singleElement()
                        .satisfies(issue -> {
                            assertThat(issue.path()).isEqualTo("variant.kind");
                            assertThat(issue.kind()).isEqualTo(Kind.REQUIRED);
                        }));

        // Polymorphic @JsonTypeInfo + @JsonSubTypes unknown discriminator -> UNKNOWN_VALUE with subtype names
        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "variant", Map.of("kind", "gamma"))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).singleElement()
                        .satisfies(issue -> {
                            assertThat(issue.path()).isEqualTo("variant.kind");
                            assertThat(issue.kind()).isEqualTo(Kind.UNKNOWN_VALUE);
                            assertThat(args(issue)).containsExactly("gamma");
                            assertThat(issue.allowed()).containsExactly("alpha", "beta", "gamma_class");
                        }));

        // Polymorphic @JsonTypeInfo WITHOUT @JsonSubTypes -> InvalidTypeIdException falls back to INVALID_JSON
        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "untagged", Map.of("kind", "unknown"))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).singleElement()
                        .satisfies(issue -> {
                            assertThat(issue.path()).isEqualTo("untagged");
                            assertThat(issue.kind()).isEqualTo(Kind.INVALID_JSON);
                        }));

        // Record compact constructor throwing IllegalArgumentException -> ValueInstantiationException -> INVALID_JSON
        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "box", Map.of("value", 0))))
                .isInstanceOfSatisfying(Refused.class, ex -> {
                    assertThat(ex.getCause()).isInstanceOf(JacksonException.class);
                    assertThat(ex.issues()).singleElement().satisfies(issue -> {
                        assertThat(issue.path()).isEqualTo("box");
                        assertThat(issue.kind()).isEqualTo(Kind.INVALID_JSON);
                    });
                });
    }

    // TODO-CASE choice validation checks scalar strings, string lists, nested record metadata, and rejects empty @Choice sets
    @Test
    @DisplayName("choice validation checks scalar strings, string lists, nested record metadata, and rejects empty @Choice sets")
    void choiceValidationAndMetadataCollection() throws NoSuchMethodException {
        Binding main = sampleBind();

        assertThat(codePaths(sampleBindMethod()))
                .containsExactly("recordWithChoice.severity", "recordsWithChoice[].severity");
        assertThat(main.choiceSlots()).extracting(ChoiceSlot::path)
                .containsExactly("variant{kind=beta}.accent", "color", "colors[]", "recordWithChoice.color",
                        "recordsWithChoice[].color");

        // Valid scalar choice, list choice, nested record, list of records, and polymorphic subtype
        Map<String, Object> validArgs = new LinkedHashMap<>();
        validArgs.put("title", "ok");
        validArgs.put("color", "RED");
        validArgs.put("colors", List.of("GREEN", "BLUE"));
        validArgs.put("recordWithChoice", Map.of("color", "RED", "severity", "NONE"));
        validArgs.put("recordsWithChoice", List.of(Map.of("color", "BLUE", "severity", "NONE")));
        validArgs.put("variant", Map.of("kind", "beta", "size", 3, "accent", "GREEN"));
        assertThat(main.call(validArgs)).isEqualTo(Arrays.asList("ok", null, null, null, new VariantB(3, "GREEN"), null,
                "RED", List.of("GREEN", "BLUE"), new NestedChoiceRecord("RED", "NONE"),
                List.of(new NestedChoiceRecord("BLUE", "NONE")), null));

        // Invalid scalar, list, nested record, record-list, and subtype @Choice values produce UNKNOWN_VALUE
        assertThatThrownBy(() -> main.call(Map.of("title", "ok", "color", "PURPLE",
                "colors", List.of("RED", "YELLOW"),
                "recordWithChoice", Map.of("color", "ORANGE", "severity", "NONE"),
                "recordsWithChoice", List.of(Map.of("color", "RED"), Map.of("color", "CYAN")),
                "variant", Map.of("kind", "beta", "size", 1, "accent", "PINK"))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).containsExactly(
                        issue("variant.accent", Kind.UNKNOWN_VALUE, List.of("PINK"),
                                List.of("RED", "GREEN", "BLUE")),
                        issue("color", Kind.UNKNOWN_VALUE, List.of("PURPLE"),
                                List.of("RED", "GREEN", "BLUE")),
                        issue("colors", Kind.UNKNOWN_VALUE, List.of("YELLOW"),
                                List.of("RED", "GREEN", "BLUE")),
                        issue("recordWithChoice.color", Kind.UNKNOWN_VALUE, List.of("ORANGE"),
                                List.of("RED", "GREEN", "BLUE")),
                        issue("recordsWithChoice[1].color", Kind.UNKNOWN_VALUE,
                                List.of("CYAN"), List.of("RED", "GREEN", "BLUE"))));

        // @Choice that filters out every constant throws IllegalStateException at bind time
        assertThatThrownBy(() -> bind("empty_choice", new EmptyChoiceAdapter(), EmptyChoiceAdapter.class.getMethod("emptyChoice", String.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("allows nothing");
    }

    // TODO-CASE reflective invocation unwraps RuntimeException and Error, wraps checked exceptions, and wraps IllegalAccessException
    @Test
    @DisplayName("reflective invocation unwraps RuntimeException and Error, wraps checked exceptions, and wraps IllegalAccessException")
    void reflectiveInvocationExceptionHandling() throws NoSuchMethodException {
        SampleAdapter adapter = new SampleAdapter();

        Binding runtimeTool = bind("sample_runtime", adapter, SampleAdapter.class.getMethod("failRuntime"));
        assertThatThrownBy(() -> runtimeTool.call(Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("boom runtime");

        Binding errorTool = bind("sample_error", adapter, SampleAdapter.class.getMethod("failError"));
        assertThatThrownBy(() -> errorTool.call(Map.of()))
                .isInstanceOf(AssertionError.class)
                .hasMessage("boom error");

        Binding checkedTool = bind("sample_checked", adapter, SampleAdapter.class.getMethod("failChecked"));
        assertThatThrownBy(() -> checkedTool.call(Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sample_checked")
                .hasMessageContaining("checked exception")
                .hasCauseInstanceOf(IOException.class);

        Method hidden = PrivateMethodHost.class.getDeclaredMethod("secretMethod", String.class);
        Binding inaccessible = new Binding(new ToolArguments("hidden_tool", new PrivateMethodHost(), hidden, List.of(), bootMapper));
        assertThatThrownBy(() -> inaccessible.call(Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("hidden_tool")
                .hasMessageContaining("not callable")
                .hasCauseInstanceOf(IllegalAccessException.class);
    }

    // TODO-CASE choice validation handles nested @JsonProperty lists, null/empty collections, polymorphic subtypes without the slot, non-record variants, and failing accessors
    @Test
    @DisplayName("choice validation handles nested @JsonProperty lists, null/empty collections, polymorphic subtypes without the slot, non-record variants, and failing accessors")
    void choiceValidationHandlesNestedListsPolymorphicSubtypesAndAccessorFailures() throws NoSuchMethodException {
        Binding extended = extendedChoices();

        // Empty list, null nested element, VariantA (lacks accent), NonRecordVariant (not a record), and null accent
        Map<String, Object> validMixed = new LinkedHashMap<>();
        validMixed.put("nestedList", Map.of("tags", Arrays.asList(null, "RED")));
        validMixed.put("variants", List.of(
                Map.of("kind", "alpha", "name", "only-a"),
                Map.of("kind", "gamma_class", "note", "plain-class"),
                Map.of("kind", "beta", "size", 2)));
        validMixed.put("singleVariant", Map.of("kind", "alpha", "name", "single-a"));
        List<?> mixed = (List<?>) Objects.requireNonNull(extended.call(validMixed));
        assertThat(mixed.get(0)).isEqualTo(new NestedListChoice(Arrays.asList(null, "RED"), null));
        List<?> variants = (List<?>) mixed.get(1);
        assertThat(variants).hasSize(3);
        assertThat(variants.get(0)).isEqualTo(new VariantA("only-a"));
        assertThat(variants.get(1)).isInstanceOfSatisfying(NonRecordVariant.class,
                variant -> assertThat(variant.note).isEqualTo("plain-class"));
        assertThat(variants.get(2)).isEqualTo(new VariantB(2, null));
        assertThat(mixed.get(2)).isEqualTo(new VariantA("single-a"));

        // Empty nested list and empty variants list, plus non-record singleVariant
        List<?> empty = (List<?>) Objects.requireNonNull(extended.call(Map.of(
                "nestedList", Map.of("tags", List.of(), "primary", "GREEN"),
                "variants", List.of(),
                "singleVariant", Map.of("kind", "gamma_class", "note", "non-record"))));
        assertThat(empty.get(0)).isEqualTo(new NestedListChoice(List.of(), "GREEN"));
        assertThat(empty.get(1)).isEqualTo(List.of());
        assertThat(empty.get(2)).isInstanceOfSatisfying(NonRecordVariant.class,
                variant -> assertThat(variant.note).isEqualTo("non-record"));

        // Invalid nested list choice, invalid nested scalar choice, and mixed list with null + VariantA + invalid VariantB
        Map<String, Object> invalidMixed = new LinkedHashMap<>();
        invalidMixed.put("nestedList", Map.of("tags", List.of("RED", "VIOLET"), "primary", "TEAL"));
        invalidMixed.put("variants", Arrays.asList(
                null,
                Map.of("kind", "alpha", "name", "skip-me"),
                Map.of("kind", "beta", "size", 5, "accent", "MAGENTA")));
        assertThatThrownBy(() -> extended.call(invalidMixed))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).containsExactly(
                        issue("variants[0]", Kind.REQUIRED, List.of(), List.of()),
                        issue("nestedList.tags", Kind.UNKNOWN_VALUE, List.of("VIOLET"),
                                List.of("RED", "GREEN", "BLUE")),
                        issue("nestedList.primary", Kind.UNKNOWN_VALUE, List.of("TEAL"),
                                List.of("RED", "GREEN", "BLUE")),
                        issue("variants[2].accent", Kind.UNKNOWN_VALUE, List.of("MAGENTA"),
                                List.of("RED", "GREEN", "BLUE"))));

        // Record accessor throwing during choice inspection wraps InvocationTargetException in IllegalStateException
        assertThatThrownBy(new FailingAccessorRecord("RED")::color).hasMessage("accessor exploded");
        assertThatThrownBy(() -> extended.call(Map.of("failing", Map.of("color", "RED"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("extended_choices")
                .hasMessageContaining("cannot read component color")
                .hasCauseInstanceOf(java.lang.reflect.InvocationTargetException.class)
                .hasRootCauseMessage("accessor exploded");
    }

    // TODO-CASE a key that several variants of a union hold is the place of a code or a choice only in the variant that declares it: the slots name the variant, and a value of another variant is never checked against them
    @Test
    @DisplayName("a key that several variants of a union hold is the place of a code or a choice only in the variant that "
            + "declares it: the slots name the variant, and a value of another variant is never checked against them")
    void aKeyOfAVariantIsThePlaceOfThatVariantOnly() throws NoSuchMethodException {
        Binding shared = bind("shared_keys", new SharedKeyAdapter(), sharedKeysMethod());

        assertThat(codePaths(sharedKeysMethod()))
                .containsExactly("ops[]{op=coded}.kind", "single{op=coded}.kind");
        assertThat(shared.choiceSlots()).extracting(ChoiceSlot::path)
                .containsExactly("ops[]{op=chosen}.kind", "single{op=chosen}.kind");

        // a plain op holds free text and a coded op holds a code: neither is checked against the choice of the chosen op
        assertThat(shared.call(Map.of("ops", List.of(
                Map.of("op", "plain", "kind", "anything"),
                Map.of("op", "coded", "kind", "UNIT"),
                Map.of("op", "chosen", "kind", "RED")),
                "single", Map.of("op", "plain", "kind", "free text")))).isEqualTo(List.of(
                List.of(new PlainOp("anything"), new CodedOp("UNIT"), new ChosenOp("RED")), new PlainOp("free text")));

        assertThatThrownBy(() -> shared.call(Map.of("ops", List.of(
                Map.of("op", "plain", "kind", "PINK"),
                Map.of("op", "chosen", "kind", "PINK")),
                "single", Map.of("op", "chosen", "kind", "TEAL"))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).containsExactly(
                        issue("ops[1].kind", Kind.UNKNOWN_VALUE, List.of("PINK"),
                                List.of("RED", "GREEN", "BLUE")),
                        issue("single.kind", Kind.UNKNOWN_VALUE, List.of("TEAL"),
                                List.of("RED", "GREEN", "BLUE"))));
    }

    // TODO-CASE a path names the variant of a union after it, and a malformed variant step is refused
    @Test
    @DisplayName("a path names the variant of a union after it, and a malformed variant step is refused")
    void slotPathsNameTheVariant() {
        assertThat(SlotPath.variant("ops[]", "op", "move")).isEqualTo("ops[]{op=move}");
        assertThat(SlotPath.parse("ops[]{op=move}.kind")).containsExactly(
                new SlotPath.Segment("ops", true, "op", "move"),
                new SlotPath.Segment("kind", false, null, null));
        assertThat(SlotPath.parse("fields.category")).extracting(SlotPath.Segment::selectsVariant)
                .containsExactly(false, false);
        assertThatThrownBy(() -> SlotPath.parse("ops[]{op}.kind")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SlotPath.parse("ops[]{op=x.kind")).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a slot is addressed by the key on the wire: the name of @JsonProperty, the component when it names none, and the default type key of a union that names none; an issue names the same key
    @Test
    @DisplayName("a slot is addressed by the key on the wire: the name of @JsonProperty, the component when it names none, and the "
            + "default type key of a union that names none; an issue names the same key")
    void slotsUseTheKeysOfTheWire() throws NoSuchMethodException {
        Binding binding = wireNames();

        assertThat(binding.choiceSlots()).extracting(ChoiceSlot::path)
                .containsExactly("renamed.main_color", "renamed.second", "union{@type=only}.color");
        assertThat(binding.call(Map.of("renamed", Map.of("main_color", "RED", "second", "BLUE"),
                "union", Map.of("@type", "only", "color", "GREEN"))))
                .isEqualTo(List.of(new RenamedChoices("RED", "BLUE"), new DefaultKeyVariant("GREEN")));
        assertThatThrownBy(() -> binding.call(Map.of(
                "renamed", Map.of("main_color", "PINK", "second", "TEAL"),
                "union", Map.of("@type", "only", "color", "GREY"))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues())
                        .extracting(Issue::path)
                        .containsExactly("renamed.main_color", "renamed.second", "union.color"));
        assertThatThrownBy(() -> binding.call(Map.of("union", Map.of("color", "RED"))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).containsExactly(
                        issue("union.@type", Kind.REQUIRED, List.of(), List.of())));
    }

    /** A parameter that a call must carry. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.PARAMETER)
    private @interface Required {
    }

    /** A declaration of an application that the walk of the slots finds. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
    private @interface Code {
    }

    /** The refusal that the application makes from the issues. */
    private static final class Refused extends RuntimeException {

        @Serial
        private static final long serialVersionUID = 1L;

        private final transient List<Issue> issues;

        private Refused(ToolArguments.Bound bound) {
            super("refused", bound.cause());
            this.issues = bound.issues();
        }

        private List<Issue> issues() {
            return issues;
        }
    }

    /** One tool: binds and calls. */
    private record Binding(ToolArguments arguments) {

        private @Nullable Object call(@Nullable Map<String, Object> given) {
            return call(given, Set.of());
        }

        private @Nullable Object call(@Nullable Map<String, Object> given, Set<String> responseOptions) {
            ToolArguments.Bound bound = arguments.bind(given, responseOptions);
            if (!bound.issues().isEmpty()) {
                throw new Refused(bound);
            }
            return arguments.invoke(bound.values());
        }

        private List<ChoiceSlot> choiceSlots() {
            return arguments.choiceSlots();
        }
    }

    private Binding bind(String name, Object bean, Method method) {
        List<ToolParameter> parameters = Arrays.stream(method.getParameters())
                .map(parameter -> ToolParameter.of(parameter, parameter.isAnnotationPresent(Required.class))).toList();
        return new Binding(new ToolArguments(name, bean, method, parameters, bootMapper));
    }

    private static List<String> codePaths(Method method) {
        List<String> paths = new ArrayList<>();
        SlotWalk.walk(method, (_, path, element) -> {
            if (element.getAnnotation(Code.class) != null) {
                paths.add(path);
            }
        });
        return paths;
    }

    private static Issue issue(String path, Kind kind, List<String> args, List<String> allowed) {
        String first = args.isEmpty() ? null : args.getFirst();
        return new Issue(path, kind, kind == Kind.WRONG_TYPE ? first : null, kind == Kind.UNKNOWN_VALUE ? first : null, allowed);
    }

    private static List<String> args(Issue issue) {
        String typeName = issue.typeName();
        String value = issue.value();
        return typeName != null ? List.of(typeName) : value != null ? List.of(value) : List.of();
    }

    // A union above the direct interfaces of a variant, and a union that is an abstract class

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "op")
    @JsonSubTypes(@JsonSubTypes.Type(value = Painted.class, name = "paint"))
    public sealed interface Change permits ColoredChange {
    }

    public sealed interface ColoredChange extends Change permits Painted {
    }

    public record Painted(@Choice(from = Color.class) String color) implements ColoredChange {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "op")
    @JsonSubTypes(@JsonSubTypes.Type(value = Circle.class, name = "circle"))
    public abstract static class Shape {

        @Choice(from = Color.class)
        public @Nullable String border;
    }

    public static final class Circle extends Shape {

        @JsonProperty("fill_color")
        @Choice(from = Color.class)
        public @Nullable String fill;
    }

    public static class SupertypeAdapter {

        public List<@Nullable Object> call(@Nullable List<Change> changes, @Nullable Shape shape) {
            return Arrays.asList(changes, shape);
        }
    }

    // TODO-CASE a value outside a closed set is refused in a variant whose union is above its direct interfaces
    @Test
    void checksTheChoicesOfAUnionAboveTheDirectInterfaces() throws NoSuchMethodException {
        Binding binding = supertypes();

        assertThatThrownBy(() -> binding.call(Map.of("changes", List.of(Map.of("op", "paint", "color", "PINK")))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues())
                        .containsExactly(issue("changes[0].color", Kind.UNKNOWN_VALUE, List.of("PINK"), List.of("RED", "GREEN", "BLUE"))));
    }

    // TODO-CASE the closed sets of a union that is an abstract class are shown and checked, its inherited fields included
    @Test
    void checksTheChoicesOfAnAbstractClassUnion() throws NoSuchMethodException {
        Binding binding = supertypes();

        assertThat(binding.choiceSlots()).extracting(ChoiceSlot::path)
                .contains("shape{op=circle}.fill_color", "shape{op=circle}.border");
        assertThatThrownBy(() -> binding.call(Map.of("shape", Map.of("op", "circle", "fill_color", "PINK", "border", "TEAL"))))
                .isInstanceOfSatisfying(Refused.class, ex -> assertThat(ex.issues()).extracting(Issue::path)
                        .containsExactlyInAnyOrder("shape.fill_color", "shape.border"));
        List<?> accepted = (List<?>) Objects.requireNonNull(binding.call(Map.of("shape", Map.of("op", "circle", "fill_color", "RED", "border", "GREEN"))));
        assertThat(accepted.get(1)).isInstanceOfSatisfying(Circle.class, circle -> {
            assertThat(circle.fill).isEqualTo("RED");
            assertThat(circle.border).isEqualTo("GREEN");
        });
    }
}
