// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Vector;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.DoubleNode;
import tools.jackson.databind.node.ObjectNode;

import io.github.jaeseongs95.commons.base.CanonicalText;
import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.base.SecretValue;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The text the signatures and digests cover: one value has one text, the same bytes on every system and in every locale, whatever order its members came in. */
@VeridgerKind("UNIT")
class CanonicalJsonTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0513")
    void aControlCharacterIsWrittenAsFourLowerCaseHexDigitsAndALoneSurrogateIsRefused() {
        JsonNode text = Json.MAPPER.valueToTree("a\u0001\u001f\u007fbcé");
        assertEquals("\"a\\u0001\\u001f\u007fbcé\"", CanonicalJson.of(text));
        for (String unpaired : new String[] {"a\ud800b", "b\udfffc"}) {
            assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(Json.MAPPER.valueToTree(unpaired)));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0514")
    void theShortEscapesAndAPairOfSurrogatesAreKept() {
        JsonNode text = Json.MAPPER.valueToTree("\b\f\n\r\t\"\\\ud83d\ude00");
        assertEquals("\"\\b\\f\\n\\r\\t\\\"\\\\\ud83d\ude00\"", CanonicalJson.of(text));
    }

    /** The members are in the order of their UTF-16 code units, at every depth, and the items of a list stay as they are. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0004")
    void theOrderOfTheMembersDoesNotChangeTheText() {
        assertEquals("{\"B\":[{\"x\":null,\"y\":true},2,1],\"a\":\"\",\"é\":{},\"한\":[]}", CanonicalJson.of(Json.MAPPER.readTree("""
                {"한": [], "a": "", "é": {}, "B": [{"y": true, "x": null}, 2, 1]}""")));
    }

    /** A number has the text ECMAScript gives the double it denotes, so 1, 1.0 and 1e0 are one value. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0515")
    @CsvSource({"1, 1", "1.0, 1", "1e0, 1", "-0.0, 0", "1.50, 1.5", "-12.25, -12.25", "9007199254740991, 9007199254740991", "-9007199254740991, -9007199254740991", "1e20, 100000000000000000000",
            "1e21, 1e+21", "1.5e300, 1.5e+300", "0.000001, 0.000001", "0.0000001, 1e-7", "0.00000125, 0.00000125", "5e-324, 5e-324"})
    void aNumberIsTheDoubleItDenotes(String written, String text) {
        assertEquals(text, CanonicalJson.of(Json.MAPPER.readTree(written)));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0034")
    @CsvSource({"9007199254740992, 9007199254740992", "9007199254740993, 9007199254740992", "100000000000000000000, 100000000000000000000"})
    void anIntegerBeyondTheExactRangeIsRefusedUnlessRoundingIsAskedFor(String written, String rounded) {
        JsonNode number = Json.MAPPER.readTree(written);
        CanonicalText.Options strict = CanonicalText.Options.STRICT;

        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(number));
        assertEquals(rounded, CanonicalJson.of(number,
                new CanonicalText.Options(strict.maxDepth(), strict.omitNullMembers(), strict.excludedTopLevel(), CanonicalText.Numbers.ROUND)));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0035")
    @ValueSource(strings = {"null", "true", "false", "0", "-0.0", "1e0", "1.50", "-12.25", "9007199254740991", "-9007199254740991", "1e21", "5e-324",
            "\"\"", "\"a\\u0000\\b\\t\\n\\f\\r\\u001f\\\"\\\\/é한\\ud83d\\ude00\"", "[]", "{}", "[1,[null,{}],\"a\"]",
            "{\"b\":{\"z\":null,\"a\":[]},\"a\":1.5,\"\\ufb33\":2,\"\\ud83d\\ude00\":3}"})
    void aTreeAndTheSameJavaValueHaveOneText(String json) {
        assertEquals(CanonicalText.of(Json.MAPPER.readValue(json, Object.class)), CanonicalJson.of(Json.MAPPER.readTree(json)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0036")
    void aTreeNestedTooDeepIsRefused() {
        assertEquals("[".repeat(257) + "]".repeat(257), CanonicalJson.of(Json.MAPPER.readTree("[".repeat(257) + "]".repeat(257))));
        JsonNode tooDeep = Json.MAPPER.readTree("[".repeat(258) + "]".repeat(258));
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(tooDeep));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0516")
    void whatIsNoFiniteNumberHasNoText() {
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(DoubleNode.valueOf(Double.POSITIVE_INFINITY)));
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(DoubleNode.valueOf(Double.NaN)));
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.of(Json.MAPPER.readTree("1e400")));
    }

    /** A null where the signature forbids it: growing a vector fills the new slot with null. */
    private static <T> T nullValue() {
        Vector<T> slot = new Vector<>();
        slot.setSize(1);
        return slot.getFirst();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0517")
    void nullInputsAreRefused() {
        assertThrows(NullPointerException.class, () -> CanonicalJson.of(nullValue()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0518")
    void digestPrefixesTheCanonicalSha256AndDigestHexOmitsPrefix() {
        JsonNode first = Json.MAPPER.readTree("{\"b\":2,\"a\":1}");
        JsonNode second = Json.MAPPER.readTree("{\"a\":1,\"b\":2}");
        String hex = Digests.sha256Hex("{\"a\":1,\"b\":2}");
        assertEquals(hex, CanonicalJson.digestHex(first));
        assertEquals(hex, CanonicalJson.digestHex(second));
        assertEquals("sha256:" + hex, CanonicalJson.digest(first));
        assertEquals("sha256:" + hex, CanonicalJson.digest(second));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0519")
    void hmacSha256AcceptsArbitraryJsonNodesAndRejectsExcludedFieldsOnNonObjects() {
        byte[] key = "signing-key-bytes-0123456789abcd".getBytes(StandardCharsets.UTF_8);
        JsonNode array = Json.MAPPER.readTree("[2,1]");
        String expected = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Digests.hmacSha256(key, "[2,1]".getBytes(StandardCharsets.UTF_8)));
        assertEquals(expected, CanonicalJson.hmacSha256(array, key));
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.hmacSha256(array, key, "sig"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0020")
    void hmacSha256ExcludesRequestedFieldsWithoutMutatingCallerDocument() {
        byte[] key = "signing-key-bytes-0123456789abcd".getBytes(StandardCharsets.UTF_8);
        ObjectNode signed = (ObjectNode) Json.MAPPER.readTree("{\"b\":2,\"sig\":\"old\",\"meta\":\"ignore\",\"a\":1}");
        ObjectNode reordered = (ObjectNode) Json.MAPPER.readTree("{\"a\":1,\"b\":2}");

        String fullTag = CanonicalJson.hmacSha256(reordered, key);
        String expectedFull = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Digests.hmacSha256(key, "{\"a\":1,\"b\":2}".getBytes(StandardCharsets.UTF_8)));
        assertEquals(expectedFull, fullTag);

        String excludingOne = CanonicalJson.hmacSha256(Json.MAPPER.readTree("{\"b\":2,\"sig\":\"old\",\"a\":1}"), key, "sig");
        assertEquals(fullTag, excludingOne);

        String excludingTwo = CanonicalJson.hmacSha256(signed, key, "sig", "meta");
        assertEquals(fullTag, excludingTwo);
        assertTrue(signed.has("sig"), "caller document is never mutated");
        assertTrue(signed.has("meta"), "caller document is never mutated");
        assertNotEquals(fullTag, CanonicalJson.hmacSha256(signed, key));

        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.hmacSha256(reordered, new byte[0]));
        assertThrows(NullPointerException.class, () -> CanonicalJson.hmacSha256(nullValue(), key));
        assertThrows(NullPointerException.class, () -> CanonicalJson.hmacSha256(reordered, CanonicalJsonTest.<byte[]>nullValue()));
        assertThrows(NullPointerException.class, () -> CanonicalJson.hmacSha256(reordered, key, nullValue()));
        assertThrows(NullPointerException.class, () -> CanonicalJson.hmacSha256(reordered, key, "sig", nullValue()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0520")
    void hmacSha256WithSecretValueMatchesRawKeyAndRemainsReusable() {
        byte[] rawKey = "secret-signing-key-0123456789abc".getBytes(StandardCharsets.UTF_8);
        String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(rawKey);
        SecretValue secretKey = SecretValue.of(encoded);
        ObjectNode document = (ObjectNode) Json.MAPPER.readTree("{\"b\":2,\"token\":\"t\",\"a\":1}");

        String expected = CanonicalJson.hmacSha256(document, rawKey, "token");
        assertEquals(expected, CanonicalJson.hmacSha256(document, secretKey, "token"));
        assertEquals(expected, CanonicalJson.hmacSha256(document, secretKey, "token"), "secret value stays live for reuse");

        SecretValue invalidBase64 = SecretValue.of("%%%not-base64%%%");
        assertThrows(IllegalArgumentException.class, () -> CanonicalJson.hmacSha256(document, invalidBase64, "token"));

        secretKey.destroy();
        assertThrows(IllegalStateException.class, () -> CanonicalJson.hmacSha256(document, secretKey, "token"));
        assertThrows(NullPointerException.class, () -> CanonicalJson.hmacSha256(nullValue(), invalidBase64));
        assertThrows(NullPointerException.class, () -> CanonicalJson.hmacSha256(document, CanonicalJsonTest.<SecretValue>nullValue()));
        assertThrows(NullPointerException.class, () -> CanonicalJson.hmacSha256(document, invalidBase64, nullValue()));
        assertThrows(NullPointerException.class, () -> CanonicalJson.hmacSha256(document, invalidBase64, CanonicalJsonTest.<String>nullValue()));
    }
}
