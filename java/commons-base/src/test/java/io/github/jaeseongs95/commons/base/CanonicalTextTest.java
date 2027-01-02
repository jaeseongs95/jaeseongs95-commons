// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The canonical JSON text of RFC 8785 that signatures and digests are taken over: one value has one text. */
@VeridgerKind("UNIT")
class CanonicalTextTest {
    private static final String EMPTY_OBJECT_DIGEST = "44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a";
    /** Null members left out and a signature that travels inside what it signs. */
    private static final CanonicalText.Options SIGNED = new CanonicalText.Options(256, true, Set.of("signature"), CanonicalText.Numbers.EXACT);
    private static final CanonicalText.Options ROUNDING = new CanonicalText.Options(256, false, Set.of(), CanonicalText.Numbers.ROUND);

    private static Map<String, @Nullable Object> object(@Nullable Object... pairs) {
        Map<String, @Nullable Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            result.put(Objects.requireNonNull((String) pairs[i], "key"), pairs[i + 1]);
        }
        return result;
    }

    // TODO-CASE The sample of RFC 8785 section 3.2.2 gives exactly the output of the RFC.
    @Test
    void theSampleOfTheRfc() {
        Map<String, @Nullable Object> input = object(
                "numbers", List.of(333333333.33333329, 1E30, 4.50, 2e-3, 0.000000000000000000000000001),
                "string", "€$\u000f\nA'B\"\\\\\"/",
                "literals", Arrays.asList(null, true, false));

        assertEquals("{\"literals\":[null,true,false],"
                + "\"numbers\":[333333333.3333333,1e+30,4.5,0.002,1e-27],\"string\":\"€$\\u000f\\nA'B\\\"\\\\\\\\\\\"/\"}", CanonicalText.of(input));
    }

    static Stream<Arguments> numbers() {
        return Stream.of(
                Arguments.of(0, "0"), Arguments.of(-0.0, "0"), Arguments.of(1, "1"), Arguments.of(1.0, "1"), Arguments.of(-1, "-1"),
                Arguments.of(4.50, "4.5"), Arguments.of(0.5, "0.5"), Arguments.of(2e-3, "0.002"), Arguments.of(0.1, "0.1"),
                Arguments.of(100, "100"), Arguments.of(12345.678, "12345.678"),
                Arguments.of(123456789012345680000d, "123456789012345680000"), Arguments.of(1e20, "100000000000000000000"),
                Arguments.of(1e21, "1e+21"), Arguments.of(1e23, "1e+23"), Arguments.of(1.5e300, "1.5e+300"),
                Arguments.of(1.7976931348623157e308, "1.7976931348623157e+308"),
                Arguments.of(1e-6, "0.000001"), Arguments.of(1.5e-6, "0.0000015"), Arguments.of(1e-7, "1e-7"),
                Arguments.of(-1.25e-10, "-1.25e-10"), Arguments.of(5e-324, "5e-324"),
                // the double 9007199254740992 is a decimal and keeps its text; the integers beyond 2**53 - 1 are refused below
                Arguments.of(9007199254740992d, "9007199254740992"), Arguments.of(9007199254740991L, "9007199254740991"),
                Arguments.of(-9007199254740991L, "-9007199254740991"));
    }

    // TODO-CASE A number has the ECMAScript text of its double, the same for every number type that holds it.
    @ParameterizedTest
    @MethodSource("numbers")
    void aNumberIsTheTextOfItsDouble(Number value, String expected) {
        assertEquals(expected, CanonicalText.of(value));
        assertEquals(expected, CanonicalText.of(new BigDecimal(value.toString())));
        assertEquals(expected, CanonicalText.of(value.doubleValue()));
        if (value.doubleValue() == Math.rint(value.doubleValue()) && Math.abs(value.doubleValue()) < 9e15) {
            assertEquals(expected, CanonicalText.of(BigInteger.valueOf(value.longValue())));
            assertEquals(expected, CanonicalText.of(value.longValue()));
        }
    }

    // TODO-CASE The integer types and float keep their exact text and the smallest doubles have the shortest decimal.
    @Test
    void eachNumberTypeKeepsItsText() {
        assertEquals("7", CanonicalText.of((byte) 7));
        assertEquals("-12", CanonicalText.of((short) -12));
        assertEquals("-2147483648", CanonicalText.of(Integer.MIN_VALUE));
        assertEquals("1.5", CanonicalText.of(1.5f));
        assertEquals("-9007199254740991", CanonicalText.of(BigInteger.valueOf(-9007199254740991L)));
        assertEquals("5e-324", CanonicalText.of(Double.MIN_VALUE));
        assertEquals("2.2250738585072014e-308", CanonicalText.of(Double.MIN_NORMAL));
    }

    static Stream<Number> integersOutOfRange() {
        return Stream.of(9007199254740992L, 9007199254740993L, -9007199254740992L, Long.MAX_VALUE, Long.MIN_VALUE,
                new BigInteger("9007199254740992"), new BigInteger("-9007199254740993"), new BigInteger("12345678901234567890"),
                BigInteger.TEN.pow(40));
    }

    // TODO-CASE An integer beyond 2^53-1 is refused by default, alone and nested, and rounded only where the caller asks.
    @ParameterizedTest
    @MethodSource("integersOutOfRange")
    void anIntegerBeyondTheExactRangeIsRefused(Number integer) {
        for (Object value : List.of(integer, List.of(object("a", integer)), object("n", integer))) {
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> CanonicalText.of(value));
            assertTrue(refused.getMessage().startsWith("an integer outside "), refused.getMessage());
        }
        assertThrows(IllegalArgumentException.class, () -> CanonicalText.of(object("n", integer), SIGNED));
        assertEquals(CanonicalText.of(integer.doubleValue()), CanonicalText.of(integer, ROUNDING));
    }

    // TODO-CASE A decimal is the text of its double, even beyond 2^53, and a type that is no JSON number is refused.
    @Test
    void aDecimalIsTheTextOfItsDouble() {
        assertEquals("0.1", CanonicalText.of(new BigDecimal("0.10")));
        assertEquals("1e+300", CanonicalText.of(new BigDecimal("1e300")));
        assertEquals("9007199254740992", CanonicalText.of(new BigDecimal("9007199254740993")));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> CanonicalText.of(new AtomicLong(1)));
        assertTrue(refused.getMessage().startsWith("not a JSON number type: "), refused.getMessage());
    }

    // TODO-CASE Every power of two and the tiny subnormals are written with the fewest digits that read back.
    @Test
    void powersOfTwoAndSubnormalsHaveTheShortestDecimal() {
        assertEquals("5.960464477539063e-8", CanonicalText.of(Math.scalb(1.0, -24)));
        assertEquals("5.684341886080802e-14", CanonicalText.of(Math.scalb(1.0, -44)));
        assertEquals("6.189700196426902e+26", CanonicalText.of(Math.scalb(1.0, 89)));
        assertEquals("7.120236347223045e-307", CanonicalText.of(Math.scalb(1.0, -1017)));
        // subnormals that Double.toString prints with two digits where ECMA-262 asks for one
        long[] bits = {1, 2, 3, 10, 12, 14, 16, 18, 20};
        String[] texts = {"5e-324", "1e-323", "1.5e-323", "5e-323", "6e-323", "7e-323", "8e-323", "9e-323", "1e-322"};
        for (int i = 0; i < bits.length; i++) {
            assertEquals(texts[i], CanonicalText.of(Double.longBitsToDouble(bits[i])));
        }
        for (int p = -1074; p <= 1023; p++) {
            double power = Math.scalb(1.0, p);
            String canonical = CanonicalText.of(power);
            assertEquals(power, Double.parseDouble(canonical), "round trip of 2^" + p + " (" + canonical + ")");
            BigDecimal shown = new BigDecimal(canonical).stripTrailingZeros();
            assertEquals(0, shown.compareTo(shortestDecimal(power, Math.max(1, shown.precision() - 1))), "fewest digits of 2^" + p + " (" + canonical + ")");
        }
    }

    /**
     * The decimal with the fewest digits, {@code from} or more, that converts back to {@code value}, ties to the even last digit:
     * the reference. When no decimal of {@code from} digits converts back, none of fewer digits does either (it is one of
     * {@code from} digits with zeros at its end), so the search may begin one digit below the answer it checks.
     */
    private static BigDecimal shortestDecimal(double value, int from) {
        BigDecimal exact = new BigDecimal(value);
        for (int precision = from; precision < 17; precision++) {
            BigDecimal down = exact.round(new MathContext(precision, RoundingMode.FLOOR));
            BigDecimal up = exact.round(new MathContext(precision, RoundingMode.CEILING));
            boolean downConverts = down.doubleValue() == value;
            boolean upConverts = up.doubleValue() == value;
            if (downConverts && upConverts && down.compareTo(up) != 0) {
                int closer = exact.subtract(down).compareTo(up.subtract(exact));
                return (closer < 0 || closer == 0 && !down.unscaledValue().testBit(0) ? down : up).stripTrailingZeros();
            }
            if (downConverts) {
                return down.stripTrailingZeros();
            }
            if (upConverts) {
                return up.stripTrailingZeros();
            }
        }
        return exact.round(new MathContext(17, RoundingMode.HALF_EVEN)).stripTrailingZeros();
    }

    // TODO-CASE Strings have only the minimal escapes of RFC 8785 and member names are sorted by UTF-16 code units.
    @Test
    void stringsHaveTheMinimalEscapesAndMembersTheirOrder() {
        StringBuilder controls = new StringBuilder();
        for (char c = 0; c < 0x20; c++) {
            controls.append(c);
        }

        assertEquals("\"\\u0000\\u0001\\u0002\\u0003\\u0004\\u0005\\u0006"
                + "\\u0007\\b\\t\\n\\u000b\\f\\r\\u000e\\u000f\\u0010\\u0011\\u0012\\u0013\\u0014\\u0015\\u0016\\u0017\\u0018\\u0019"
                + "\\u001a\\u001b\\u001c\\u001d\\u001e\\u001f\"", CanonicalText.of(controls.toString()));
        assertEquals("\" a/b\u007f😀한글\\\"\\\\\"", CanonicalText.of(" a/b\u007f😀한글\"\\"));
        // UTF-16 order: "" < "B" < "a" < U+1F600 (code units D83D DE00) < U+FB33, unlike the order of the code points or of UTF-8
        String fb33 = Character.toString(0xFB33);
        assertEquals("{\"\":5,\"B\":3,\"a\":4,\"\uD83D\uDE00\":2,\"" + fb33 + "\":1}",
                CanonicalText.of(object(fb33, 1, "\uD83D\uDE00", 2, "B", 3, "a", 4, "", 5)));
    }

    private static Map<String, @Nullable Object> call() {
        return object("operationKey", "r1", "entity", "defect", "fields", object("title", "t", "project_id", "p"),
                "ops", List.of(object("op", "save"), object("op", "link")));
    }

    private static Map<String, @Nullable Object> callWith(String name, @Nullable Object value) {
        Map<String, @Nullable Object> changed = call();
        changed.put(name, value);
        return changed;
    }

    private static String signedDigest(Map<?, ?> value) {
        return Digests.sha256Hex(CanonicalText.of(value, SIGNED));
    }

    // TODO-CASE A digest ignores member order, the spelling of numbers and an excluded top-level member, and differs for any other change.
    @Test
    void theDigestChangesWithTheContentOnly() {
        String digest = signedDigest(call());

        assertEquals(EMPTY_OBJECT_DIGEST, signedDigest(Map.of()));
        assertEquals(digest, signedDigest(object("ops", List.of(object("op", "save"), object("op", "link")),
                "fields", object("project_id", "p", "title", "t"), "entity", "defect", "operationKey", "r1")));
        assertEquals(signedDigest(object("n", 1)), signedDigest(object("n", 1.0)));
        assertEquals(signedDigest(object("n", 1)), signedDigest(object("n", new BigDecimal("1.00"))));
        assertEquals(digest, signedDigest(callWith("signature", "whatever")));
        assertEquals(digest, signedDigest(callWith("signature", null)));
        Map<String, @Nullable Object> withoutKey = call();
        withoutKey.remove("operationKey");
        Stream.of(
                callWith("entity", "task"),
                callWith("fields", object("title", "T", "project_id", "p")),
                callWith("ops", List.of(object("op", "link"), object("op", "save"))),
                callWith("ops", List.of(object("op", "save"), object("op", "link"), object("op", "save"))),
                callWith("ops", List.of(object("op", "save"))),
                callWith("note", "x"),
                withoutKey,
                callWith("fields", "{\"title\":\"t\",\"project_id\":\"p\"}"))
                .forEach(other -> assertNotEquals(digest, signedDigest(other), other::toString));
        assertNotEquals(signedDigest(object()), signedDigest(object("a", "")));
        assertNotEquals(signedDigest(object("a", 1)), signedDigest(object("a", "1")));
    }

    // TODO-CASE Where null members are left out they are left out at every depth.
    @Test
    void nullMembersAreLeftOutWhereAsked() {
        String without = signedDigest(object("operationKey", "k", "entity", "defect", "fields", object("title", "t"),
                "ops", List.of(object("op", "save", "fields", object("title", "t")))));
        Map<String, @Nullable Object> fields = object("title", "t", "owner_actor_id", null, "deeper", object("x", null));
        Map<String, @Nullable Object> with = object("operationKey", "k", "entity", "defect", "note", null, "fields", fields,
                "ops", List.of(object("op", "save", "reason", null, "fields", object("title", "t", "a", null))));

        // "deeper" holds only a null member, so it stays as an empty object
        assertNotEquals(without, signedDigest(with));
        fields.remove("deeper");
        assertEquals(without, signedDigest(with));
        assertEquals(EMPTY_OBJECT_DIGEST, signedDigest(object("a", null)));
        assertEquals(signedDigest(object("fields", object())), signedDigest(object("fields", object("owner_actor_id", null))));
        assertNotEquals(EMPTY_OBJECT_DIGEST, signedDigest(object("fields", object("owner_actor_id", null))));
        assertEquals("{\"a\":null}", CanonicalText.of(object("a", null)), "by default every member is written");
    }

    // TODO-CASE The elements of a list stay, null or not, and keep their place.
    @Test
    void nullArrayElementsAreKept() {
        assertNotEquals(signedDigest(object("a", List.of())), signedDigest(object("a", Collections.singletonList(null))));
        assertNotEquals(signedDigest(object("a", List.of(1))), signedDigest(object("a", Arrays.asList(null, 1))));
        assertNotEquals(signedDigest(object("a", Arrays.asList(1, null))), signedDigest(object("a", Arrays.asList(null, 1))));
        assertEquals(signedDigest(object("a", List.of(object("x", 1)))), signedDigest(object("a", List.of(object("x", 1, "y", null)))));
        assertEquals(signedDigest(object("a", List.of(object()))), signedDigest(object("a", List.of(object("y", null)))));
        assertNotEquals(signedDigest(object("a", List.of())), signedDigest(object("a", List.of(object("y", null)))));
    }

    /** {@code levels} objects, each the only member "a" of the next one, around an empty object. */
    private static Map<String, @Nullable Object> nested(int levels) {
        Map<String, @Nullable Object> value = object();
        for (int i = 0; i < levels; i++) {
            value = object("a", value);
        }
        return value;
    }

    // TODO-CASE A value at depth 256 is written and one at 257 is refused; only the top-level member of an excluded name is left out.
    @Test
    void theDepthLimitHoldsAndOnlyTheTopLevelMemberIsExcluded() {
        Map<String, @Nullable Object> deepWithNull = nested(300);
        deepWithNull.put("n", null);
        List<Object> deepList = new ArrayList<>();
        List<Object> inner = deepList;
        for (int i = 0; i < 300; i++) {
            List<Object> next = new ArrayList<>();
            inner.add(next);
            inner = next;
        }
        String digest = signedDigest(object("a", 1));

        assertEquals(64, signedDigest(nested(256)).length());
        for (Map<String, @Nullable Object> tooDeep : List.of(nested(257), deepWithNull, object("a", deepList))) {
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> signedDigest(tooDeep));
            assertEquals("JSON value nested deeper than 256", refused.getMessage());
        }
        assertEquals(digest, signedDigest(object("a", 1, "signature", "x")));
        assertEquals(digest, signedDigest(object("a", 1, "signature", null)));
        assertEquals(digest, signedDigest(object("a", 1, "b", null, "signature", "x")));
        assertNotEquals(signedDigest(object("a", object())), signedDigest(object("a", object("signature", "x"))));
    }

    static Stream<Arguments> notJson() {
        return Stream.of(
                Arguments.of("a JSON number must be finite", object("a", Double.NaN)),
                Arguments.of("a JSON number must be finite", object("a", Double.POSITIVE_INFINITY)),
                Arguments.of("a JSON number must be finite", object("a", new BigDecimal("1e999"))),
                Arguments.of("unpaired surrogate", object("a", "x\ud83d")),
                Arguments.of("unpaired surrogate", object("a", "\ud83dx")),
                Arguments.of("unpaired surrogate", object("a", "\ude00x")),
                Arguments.of("unpaired surrogate", object("\ud83d", 1)),
                Arguments.of("a JSON object member name must be a String", new LinkedHashMap<Object, Object>(Map.of(1, "x"))),
                Arguments.of("not a JSON value: java.lang.Object", object("a", new Object())),
                Arguments.of("not a JSON value: java.util.Date", object("a", new Date(0))),
                Arguments.of("JSON value nested deeper than 256", nested(300)));
    }

    // TODO-CASE Something that is not JSON is refused, never written as something else.
    @ParameterizedTest
    @MethodSource("notJson")
    void notJsonIsRefused(String reason, Map<?, ?> value) {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> CanonicalText.of(value));
        assertTrue(refused.getMessage().contains(reason), refused.getMessage());
    }

    // TODO-CASE A view reads a value of another model one level at a time, before a member is judged null.
    @Test
    void aViewGivesTheJavaModelOfEachLevel() {
        record Boxed(@Nullable Object value) {
        }
        Object value = new Boxed(object("b", new Boxed(List.of(new Boxed(1))), "a", new Boxed(null)));

        assertEquals("{\"b\":[1]}", CanonicalText.of(value, SIGNED, item -> item instanceof Boxed boxed ? boxed.value() : item));
    }

    // TODO-CASE Options without a depth or with a missing name are refused, and the excluded names are a copy.
    @Test
    void optionsAreCheckedAndCopied() {
        assertThrows(IllegalArgumentException.class, () -> new CanonicalText.Options(-1, false, Set.of(), CanonicalText.Numbers.EXACT));
        Set<String> names = new HashSet<>(Set.of("a"));
        CanonicalText.Options options = new CanonicalText.Options(1, false, names, CanonicalText.Numbers.EXACT);
        names.add("b");
        assertEquals("{\"b\":2}", CanonicalText.of(object("a", 1, "b", 2), options));
    }
}
