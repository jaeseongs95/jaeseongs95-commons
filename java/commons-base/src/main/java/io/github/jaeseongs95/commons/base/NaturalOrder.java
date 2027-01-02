// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Comparator;

/**
 * The order of names as a person reads release names and numbered items: a run of ASCII digits is compared by its number, so {@code 1.0.9} comes before {@code 1.0.10} and
 * {@code 9.0.0} before {@code 10.0.0}; every other character is compared as it is. Names that the runs make equal ({@code 1.01} and {@code 1.1}) are told apart by their text,
 * so the order is total and consistent with {@code equals}.
 */
public final class NaturalOrder implements Comparator<String> {
    /** The order, ascending. */
    public static final Comparator<String> ASCENDING = new NaturalOrder();

    /**
     * The order of identifiers that end in a number behind their last {@code -}, such as {@code APP-ITEM-0012}, where the number is padded with zeros and grows longer past
     * the padding: by the text up to that {@code -}, then the shorter identifier first, then by the text. A database gives the same order with the same three terms, which
     * is why this is not {@link #ASCENDING}.
     */
    public static final Comparator<String> BY_NUMBER_AFTER_PREFIX = Comparator.comparing((String id) -> id.substring(0, id.lastIndexOf('-') + 1))
            .thenComparingInt(String::length)
            .thenComparing(Comparator.naturalOrder());

    private NaturalOrder() {
    }

    @Override
    public int compare(String left, String right) {
        int i = 0;
        int j = 0;
        while (i < left.length() && j < right.length()) {
            if (isDigit(left.charAt(i)) && isDigit(right.charAt(j))) {
                int leftEnd = digitsEnd(left, i);
                int rightEnd = digitsEnd(right, j);
                int byNumber = compareNumbers(left, i, leftEnd, right, j, rightEnd);
                if (byNumber != 0) {
                    return byNumber;
                }
                i = leftEnd;
                j = rightEnd;
            } else {
                int byChar = Character.compare(left.charAt(i), right.charAt(j));
                if (byChar != 0) {
                    return byChar;
                }
                i++;
                j++;
            }
        }
        int byRest = Integer.compare(left.length() - i, right.length() - j);
        return byRest != 0 ? byRest : left.compareTo(right);
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static int digitsEnd(String text, int start) {
        int end = start;
        while (end < text.length() && isDigit(text.charAt(end))) {
            end++;
        }
        return end;
    }

    /** Two runs of digits by their value, of any length: without the leading zeros the longer run is the larger number. */
    private static int compareNumbers(String left, int leftStart, int leftEnd, String right, int rightStart,
            int rightEnd) {
        int l = skipZeros(left, leftStart, leftEnd);
        int r = skipZeros(right, rightStart, rightEnd);
        int byLength = Integer.compare(leftEnd - l, rightEnd - r);
        if (byLength != 0) {
            return byLength;
        }
        for (; l < leftEnd; l++, r++) {
            int byDigit = Character.compare(left.charAt(l), right.charAt(r));
            if (byDigit != 0) {
                return byDigit;
            }
        }
        return 0;
    }

    private static int skipZeros(String text, int start, int end) {
        int at = start;
        while (at < end - 1 && text.charAt(at) == '0') {
            at++;
        }
        return at;
    }
}
