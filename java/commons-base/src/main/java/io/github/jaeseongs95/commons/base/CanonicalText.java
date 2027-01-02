// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.jspecify.annotations.Nullable;

/**
 * The canonical text of a JSON value, the JSON Canonicalization Scheme of <a href="https://www.rfc-editor.org/rfc/rfc8785">RFC 8785</a>: no insignificant white space, the members
 * of an object sorted by the UTF-16 code units of their names (section 3.2.3), strings with the minimal escapes of section 3.2.2.2, and numbers as the text that ECMAScript's
 * {@code Number.prototype.toString} gives the IEEE 754 double (section 3.2.2.3, ECMA-262 "Number::toString"). Signatures and digests are made over its UTF-8 bytes, so the bytes are
 * fixed by that specification and not by a JSON library. Pure JDK, so a program without one computes the same bytes.
 *
 * <p>A value is a Java model of JSON: {@code null}, {@link Boolean}, {@link String}, a {@link Byte}, {@link Short}, {@link Integer}, {@link Long}, {@link BigInteger}, {@link Float},
 * {@link Double} or {@link BigDecimal}, a {@link List} and a {@link Map} with {@link String} names. Anything else is an {@link IllegalArgumentException}, and so are a number that is not
 * finite, a string that holds an unpaired surrogate (it has no UTF-8 form; the RFC makes it an error) and a value nested deeper than the limit.
 *
 * <p>A decimal number ({@link Float}, {@link Double}, {@link BigDecimal}) is read as its double, as section 3.1 of the RFC asks. An integer type is exact to its reader, so by default
 * ({@link Numbers#EXACT}) one outside [-(2**53)+1, (2**53)-1] is refused: as a double, {@code 9007199254740993} is {@code 9007199254740992}, and two different integers would have one
 * text and one signature (<a href="https://www.rfc-editor.org/rfc/rfc7493#section-2.2">RFC 7493 section 2.2</a>).
 */
public final class CanonicalText {
    private static final int MAX_INTEGER_DIGITS = 21;
    private static final int MIN_FRACTION_EXPONENT = -6;
    private static final MathContext ONE_DIGIT = new MathContext(1, RoundingMode.HALF_EVEN);
    /** The largest integer below which every integer is exactly a double: 2**53 - 1 (ECMAScript {@code Number.MAX_SAFE_INTEGER}). */
    private static final long MAX_SAFE_INTEGER = (1L << 53) - 1;

    private CanonicalText() {
    }

    /** What is done with an integer that no double holds exactly. */
    public enum Numbers {
        /** Refuses a {@link Long} or {@link BigInteger} outside [-(2**53)+1, (2**53)-1]. */
        EXACT,
        /** Rounds it to the nearest double, as ECMAScript does; two integers can then have one text. */
        ROUND
    }

    /**
     * How a value is written.
     *
     * @param maxDepth the greatest depth a value may be at: the whole value is at depth 0, what a list or an object at depth {@code n} holds is at depth {@code n + 1}
     * @param omitNullMembers whether an object member whose value is {@code null} is left out, at every depth; the {@code null} elements of a list stay
     * @param excludedTopLevel names of members of the whole value, when it is an object, that are left out (a signature that travels inside what it signs)
     * @param numbers what is done with an integer that no double holds exactly
     */
    public record Options(int maxDepth, boolean omitNullMembers, Set<String> excludedTopLevel, Numbers numbers) {
        /** A depth of 256, every member written, and no integer rounded. */
        public static final Options STRICT = new Options(256, false, Set.of(), Numbers.EXACT);

        /**
         * Copies the excluded names.
         *
         * @throws NullPointerException when {@code excludedTopLevel}, one of its names or {@code numbers} is {@code null}
         * @throws IllegalArgumentException when {@code maxDepth} is negative
         */
        public Options {
            if (maxDepth < 0) {
                throw new IllegalArgumentException("maxDepth must not be negative: " + maxDepth);
            }
            excludedTopLevel = Set.copyOf(excludedTopLevel);
            Objects.requireNonNull(numbers, "numbers");
        }
    }

    /**
     * The canonical text under {@link Options#STRICT}.
     *
     * @param value the value
     * @return the canonical JSON text
     * @throws IllegalArgumentException when {@code value} is not JSON as the class comment says
     */
    public static String of(@Nullable Object value) {
        return of(value, Options.STRICT);
    }

    /**
     * The canonical text under the given options.
     *
     * @param value the value
     * @param options how it is written
     * @return the canonical JSON text
     * @throws NullPointerException when {@code options} is {@code null}
     * @throws IllegalArgumentException when {@code value} is not JSON as the class comment says
     */
    public static String of(@Nullable Object value, Options options) {
        return of(value, options, UnaryOperator.identity());
    }

    /**
     * The canonical text of a value of another model of JSON (the tree of a JSON library, for example), which is read one level at a time.
     *
     * @param value the value
     * @param options how it is written
     * @param view applied once to the value and to everything it holds that is written or left out as {@code null}, never to an excluded member; it gives the Java model of one level,
     *     whose members and elements are given to it in turn
     * @return the canonical JSON text
     * @throws NullPointerException when {@code options} or {@code view} is {@code null}
     * @throws IllegalArgumentException when what {@code view} gives is not JSON as the class comment says
     */
    public static String of(@Nullable Object value, Options options, UnaryOperator<@Nullable Object> view) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(view, "view");
        StringBuilder out = new StringBuilder(128);
        new Writing(out, options, view).value(view.apply(value), 0);
        return out.toString();
    }

    /** One call's walk over the value. */
    private record Writing(StringBuilder out, Options options, UnaryOperator<@Nullable Object> view) {
        void value(@Nullable Object value, int depth) {
            if (depth > options.maxDepth()) {
                throw new IllegalArgumentException("JSON value nested deeper than " + options.maxDepth());
            }
            switch (value) {
                case null -> out.append("null");
                case Boolean bool -> out.append(bool.booleanValue());
                case String text -> string(out, text);
                case Number number -> out.append(number(number, options.numbers()));
                case Map<?, ?> map -> object(map, depth);
                case List<?> list -> array(list, depth);
                default -> throw new IllegalArgumentException("not a JSON value: " + value.getClass().getName());
            }
        }

        private void object(Map<?, ?> map, int depth) {
            // Each member is judged in one order (name, exclusion, view, null), and what the view gave is what is written.
            List<Map.Entry<String, @Nullable Object>> members = new ArrayList<>(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String name)) {
                    throw new IllegalArgumentException("a JSON object member name must be a String");
                }
                if (depth == 0 && options.excludedTopLevel().contains(name)) {
                    continue;
                }
                @Nullable Object value = view.apply(entry.getValue());
                if (options.omitNullMembers() && value == null) {
                    continue;
                }
                members.add(new AbstractMap.SimpleImmutableEntry<>(name, value));
            }
            // String.compareTo orders by UTF-16 code units, which is the order RFC 8785 section 3.2.3 asks for.
            members.sort(Map.Entry.comparingByKey());
            out.append('{');
            String separator = "";
            for (Map.Entry<String, @Nullable Object> member : members) {
                out.append(separator);
                string(out, member.getKey());
                out.append(':');
                value(member.getValue(), depth + 1);
                separator = ",";
            }
            out.append('}');
        }

        private void array(List<?> list, int depth) {
            out.append('[');
            String separator = "";
            for (Object element : list) {
                out.append(separator);
                value(view.apply(element), depth + 1);
                separator = ",";
            }
            out.append(']');
        }
    }

    /** RFC 8785 section 3.2.2.2: only {@code "}, {@code \} and the control characters are escaped. */
    private static void string(StringBuilder out, String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\t' -> out.append("\\t");
                case '\n' -> out.append("\\n");
                case '\f' -> out.append("\\f");
                case '\r' -> out.append("\\r");
                default -> {
                    if (c < 0x20) {
                        out.append("\\u00").append(Character.forDigit(c >> 4, 16)).append(Character.forDigit(c & 0xf, 16));
                    } else if (Character.isHighSurrogate(c) && i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) {
                        out.append(c).append(text.charAt(++i));
                    } else if (Character.isSurrogate(c)) {
                        throw new IllegalArgumentException("a string with an unpaired surrogate has no UTF-8 form");
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }

    /** RFC 8785 section 3.2.2.3 and ECMA-262 Number::toString: k digits, the decimal exponent n, and the layout they choose. */
    private static String number(Number number, Numbers numbers) {
        double value = switch (number) {
            case Byte integer -> integer;
            case Short integer -> integer;
            case Integer integer -> integer;
            case Long integer -> {
                if (numbers == Numbers.EXACT && (integer < -MAX_SAFE_INTEGER || integer > MAX_SAFE_INTEGER)) {
                    throw outOfRange();
                }
                yield integer.doubleValue();
            }
            case BigInteger integer -> {
                if (numbers == Numbers.EXACT && integer.abs().compareTo(BigInteger.valueOf(MAX_SAFE_INTEGER)) > 0) {
                    throw outOfRange();
                }
                yield integer.doubleValue();
            }
            case Float decimal -> decimal.doubleValue();
            case Double decimal -> decimal;
            case BigDecimal decimal -> decimal.doubleValue();
            default -> throw new IllegalArgumentException("not a JSON number type: " + number.getClass().getName());
        };
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("a JSON number must be finite");
        }
        if (value == 0) {
            return "0";
        }
        BigDecimal shortest = shortestDigits(Math.abs(value));
        String digits = shortest.unscaledValue().toString();
        int k = digits.length();
        int n = k - shortest.scale(); // 10^(n-1) <= |value| < 10^n
        StringBuilder text = new StringBuilder(value < 0 ? "-" : "");
        if (k <= n && n <= MAX_INTEGER_DIGITS) {
            text.append(digits).repeat('0', n - k);
        } else if (0 < n && n <= MAX_INTEGER_DIGITS) {
            text.append(digits, 0, n).append('.').append(digits, n, k);
        } else if (MIN_FRACTION_EXPONENT < n && n <= 0) {
            text.append("0.").repeat('0', -n).append(digits);
        } else {
            int exponent = n - 1;
            text.append(digits.charAt(0));
            if (k > 1) {
                text.append('.').append(digits, 1, k);
            }
            text.append('e').append(exponent < 0 ? '-' : '+').append(Math.abs(exponent));
        }
        return text.toString();
    }

    /**
     * The decimal with the fewest significant digits that reads back as the double. {@link Double#toString(double)} gives it, except for a few subnormals where it writes two
     * digits although one reads back as the same double ({@code 4.9e-324} for {@code 5e-324}).
     */
    private static BigDecimal shortestDigits(double magnitude) {
        BigDecimal decimal = new BigDecimal(Double.toString(magnitude)).stripTrailingZeros();
        if (decimal.precision() == 2) {
            BigDecimal oneDigit = decimal.round(ONE_DIGIT);
            if (oneDigit.doubleValue() == magnitude) {
                return oneDigit.stripTrailingZeros();
            }
        }
        return decimal;
    }

    private static IllegalArgumentException outOfRange() {
        return new IllegalArgumentException("an integer outside [-(2**53)+1, (2**53)-1] has no exact canonical form (RFC 7493 section 2.2); send it as a string");
    }
}
