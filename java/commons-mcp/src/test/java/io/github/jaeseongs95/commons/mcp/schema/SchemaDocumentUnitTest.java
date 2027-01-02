// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Direct unit tests for {@link SchemaDocument} covering deep copies, {@code $ref} resolution, array item paths,
 * {@code additionalProperties} closing, enum restriction, description rewriting, nullability, and the result
 * envelope wrapping.
 */
@VeridgerKind("UNIT")
class SchemaDocumentUnitTest {

    private static final ResultEnvelope ENVELOPE = ResultEnvelope.standard("fields", "structured_only");

    // TODO-CASE SchemaDocument handles $ref, array items, missing paths, closeObjects, allowNull, and wrapInEnvelope
    @Test
    @DisplayName("SchemaDocument handles $ref, array items, missing paths, closeObjects, allowNull, and wrapInEnvelope")
    void exercisesAllSchemaDocumentOperations() {
        Map<String, Object> itemSchema = new LinkedHashMap<>();
        itemSchema.put("type", "object");
        itemSchema.put("properties", new LinkedHashMap<>(Map.of(
                "code", new LinkedHashMap<>(Map.of("type", "string", "description", "key.code")),
                "alreadyNull", new LinkedHashMap<>(Map.of("type", "null")))));

        Map<String, Object> defs = new LinkedHashMap<>();
        defs.put("Entry", itemSchema);

        Map<String, Object> props = new LinkedHashMap<>();
        props.put("items", new LinkedHashMap<>(Map.of("type", "array", "items", Map.of("$ref", "#/$defs/Entry"))));
        props.put("brokenRef", new LinkedHashMap<>(Map.of("$ref", "#/$defs/Missing")));
        props.put("externalRef", new LinkedHashMap<>(Map.of("$ref", "https://example.com/other")));
        props.put("openMap", new LinkedHashMap<>(Map.of("type", "object")));
        props.put("alreadyClosed", new LinkedHashMap<>(Map.of("type", "object", "properties", Map.of(),
                "additionalProperties", Boolean.TRUE)));
        props.put("notArray", new LinkedHashMap<>(Map.of("type", "string")));
        props.put("union", List.of(new LinkedHashMap<>(Map.of("description", "key.union"))));

        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        raw.put("$defs", defs);
        raw.put("type", "object");
        raw.put("properties", props);

        SchemaDocument doc = SchemaDocument.copyOf(raw);
        doc.closeObjects();
        assertThat(doc.toSdk()).containsEntry("additionalProperties", Boolean.FALSE);
        assertThat(raw).doesNotContainKey("additionalProperties");
        Map<?, ?> entry = map(map(doc.toSdk().get("$defs")).get("Entry"));
        Map<?, ?> rootProperties = map(doc.toSdk().get("properties"));
        Map<?, ?> code = map(map(entry.get("properties")).get("code"));
        assertThat(entry.get("additionalProperties")).as("a definition is closed too").isEqualTo(Boolean.FALSE);
        assertThat(map(rootProperties.get("openMap")).containsKey("additionalProperties")).as("a map of free keys stays open").isFalse();
        assertThat(map(rootProperties.get("alreadyClosed")).get("additionalProperties")).isEqualTo(Boolean.TRUE);

        doc.restrict("items[].code", List.of());
        assertThat(code.containsKey("enum")).as("no values restrict nothing").isFalse();
        doc.restrict("items[].code", List.of("A", "B"));
        assertThat(code.get("enum")).isEqualTo(List.of("A", "B"));
        assertThat(doc.description("items[].code")).contains("key.code");
        doc.describe("items[].code", "updated.desc");
        assertThat(doc.description("items[].code")).contains("updated.desc");

        // Missing paths, broken $ref, non-array item path, and non-string description
        assertThat(doc.description("noSuch.field")).isEmpty();
        assertThat(doc.description("notArray[].x")).isEmpty();
        assertThat(doc.description("brokenRef.x")).isEmpty();
        assertThat(doc.description("externalRef.x")).isEmpty();

        doc.rewriteDescriptions(key -> "resolved:" + key);
        assertThat(doc.description("items[].code")).contains("resolved:updated.desc");

        doc.allowNullProperties();
        assertThat(code.get("type")).isEqualTo(List.of("string", "null"));
        assertThat(map(map(entry.get("properties")).get("alreadyNull")).get("type")).isEqualTo("null");
        doc.wrapInEnvelope(ENVELOPE);
        assertThat(doc.toSdk()).containsKey("$schema").containsKey("$defs");
        assertThat(doc.toSdk().get("required")).isEqualTo(List.of("schemaVersion", "ok"));

        // wrapInEnvelope without $schema or $defs
        SchemaDocument minimal = SchemaDocument.copyOf(Map.of("type", "object", "properties", Map.of()));
        minimal.wrapInEnvelope(ENVELOPE);
        assertThat(minimal.toSdk()).doesNotContainKey("$schema").doesNotContainKey("$defs");
    }

    // TODO-CASE every map of a copy is an object of the document, whatever maps the SDK hands over (immutable ones included): edits reach the nested objects before and after the envelope is made, and the original is never changed
    @Test
    @DisplayName("every map of a copy is an object of the document, whatever maps the SDK hands over (immutable ones included): edits reach the nested objects before and after the envelope is made, and the original is never changed")
    void copiesEveryNestedMapSoThatEditsReachIt() {
        Map<String, Object> raw = Map.of("type", "object",
                "properties", Map.of("name", Map.of("type", "string", "description", "key.name"),
                        "rows", Map.of("type", "array", "items", Map.of("type", "object", "properties",
                                Map.of("id", Map.of("type", "string", "description", "key.id"))))));

        SchemaDocument doc = SchemaDocument.copyOf(raw);
        doc.describe("name", "edited.name");
        doc.restrict("rows[].id", List.of("A"));
        doc.addResponseOptions(ENVELOPE, "fields", "structured");
        assertThat(doc.description("name")).contains("edited.name");
        assertThat(doc.supportsField("rows.id")).isTrue();
        assertThat(doc.supportsField("rows.missing")).isFalse();

        doc.wrapInEnvelope(ENVELOPE);
        doc.rewriteDescriptions(text -> "resolved:" + text);
        assertThat(doc.description("data.name")).contains("resolved:edited.name");
        assertThat(doc.description("error.code")).isEmpty();
        assertThat(doc.description("error.issues[].path")).isEmpty();
        doc.describe("data.rows[].id", "after.wrap");
        assertThat(doc.description("data.rows[].id")).contains("after.wrap");
        doc.allowNullProperties();
        doc.allowFieldSelection();
        Map<?, ?> data = map(map(doc.toSdk().get("properties")).get("data"));
        assertThat(map(map(data.get("properties")).get("name")).get("type")).isEqualTo(List.of("string", "null"));
        assertThat(doc.toSdk().containsKey("required")).isFalse();

        assertThat(raw.get("properties")).as("the original is as it was").isEqualTo(Map.of("name",
                Map.of("type", "string", "description", "key.name"), "rows", Map.of("type", "array", "items",
                        Map.of("type", "object", "properties", Map.of("id", Map.of("type", "string", "description", "key.id"))))));
    }

    // TODO-CASE a path that names a variant of a union edits that variant only, whether the generator merged the type key into the variant, put it beside a $ref, or left it in an allOf; the same key of another variant is left as it is
    @Test
    @DisplayName("a path that names a variant of a union edits that variant only, whether the generator merged the type key "
            + "into the variant, put it beside a $ref, or left it in an allOf; the same key of another variant is left as it is")
    void aVariantPathEditsThatVariantOnly() {
        SchemaDocument doc = SchemaDocument.copyOf(unionOfVariants());
        doc.restrict("ops[]{op=coded}.kind", List.of("UNIT", "SEC"));
        doc.restrict("ops[]{op=chosen}.kind", List.of("RED"));
        doc.describe("ops[]{op=plain}.kind", "plain text");
        doc.suggest("ops[]{op=plain}.kind", List.of("text", "TEXT"));
        doc.restrict("ops[]{op=missing}.kind", List.of("NEVER"));

        Map<?, ?> sdk = doc.toSdk();
        List<?> branches = (List<?>) map(map(map(sdk.get("properties")).get("ops")).get("items")).get("anyOf");
        Map<?, ?> codedKind = map(map(map(branches.getFirst()).get("properties")).get("kind"));
        Map<?, ?> chosenKind = map(map(map(map(sdk.get("$defs")).get("Chosen")).get("properties")).get("kind"));
        Map<?, ?> plainKind = map(map(map(map(sdk.get("$defs")).get("Plain")).get("properties")).get("kind"));
        assertThat(codedKind.get("enum")).isEqualTo(List.of("UNIT", "SEC"));
        assertThat(codedKind.get("description")).isEqualTo("key.coded");
        assertThat(chosenKind.get("enum")).isEqualTo(List.of("RED"));
        assertThat(chosenKind.get("description")).isEqualTo("key.chosen");
        assertThat(plainKind.get("examples")).isEqualTo(List.of("text", "TEXT"));
        assertThat(plainKind.containsKey("enum")).as("examples close nothing").isFalse();
        assertThat(codedKind.containsKey("examples")).isFalse();
        assertThat(plainKind.get("description")).isEqualTo("plain text");
        assertThat(doc.description("ops[]{op=coded}.kind")).contains("key.coded");
        assertThat(doc.description("ops[]{op=chosen}.kind")).contains("key.chosen");
        assertThat(doc.description("ops[]{op=missing}.kind")).isEmpty();
    }

    /** A list of a union whose variants all hold a {@code kind}, each written in another way the generator writes them. */
    private static Map<String, Object> unionOfVariants() {
        Map<String, Object> coded = Map.of("type", "object", "properties", Map.of(
                "op", Map.of("const", "coded"), "kind", Map.of("type", "string", "description", "key.coded")));
        Map<String, Object> chosen = Map.of("$ref", "#/$defs/Chosen", "type", "object", "properties",
                Map.of("op", Map.of("const", "chosen")));
        Map<String, Object> plain = Map.of("allOf", List.of(Map.of("$ref", "#/$defs/Plain"),
                Map.of("type", "object", "properties", Map.of("op", Map.of("enum", List.of("plain"))))));
        return Map.of("type", "object",
                "$defs", Map.of(
                        "Chosen", Map.of("type", "object", "properties",
                                Map.of("kind", Map.of("type", "string", "description", "key.chosen"))),
                        "Plain", Map.of("type", "object", "properties",
                                Map.of("kind", Map.of("type", "string", "description", "key.plain")))),
                "properties", Map.of("ops", Map.of("type", "array", "items", Map.of("anyOf",
                        List.of(coded, chosen, plain)))));
    }

    private static Map<?, ?> map(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<?, ?>) value;
    }
}
