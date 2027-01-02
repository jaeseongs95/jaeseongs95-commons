// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.OptionalLong;

/** Numbers that a caller gave in whatever type its reader chose, taken as whole numbers of a range. */
public final class WholeNumbers {
    private WholeNumbers() {
    }

    /**
     * The whole number that a {@link Number} is, brought into the range: one below it gives {@code min}, one above it {@code max}. The types read are {@link Byte},
     * {@link Short}, {@link Integer}, {@link Long}, {@link BigInteger}, {@link BigDecimal}, {@link Double} and {@link Float}.
     *
     * @param raw the number
     * @param min the least result
     * @param max the greatest result
     * @return the number in the range, empty for a number with a fraction, one that is not finite and one of another type
     * @throws NullPointerException when {@code raw} is {@code null}
     * @throws IllegalArgumentException when {@code min} is greater than {@code max}
     */
    public static OptionalLong clamp(Number raw, long min, long max) {
        if (min > max) {
            throw new IllegalArgumentException("min " + min + " is greater than max " + max);
        }
        return switch (raw) {
            case Byte _, Short _, Integer _, Long _ -> OptionalLong.of(Math.clamp(raw.longValue(), min, max));
            case BigInteger integer -> OptionalLong.of(integer.max(BigInteger.valueOf(min)).min(BigInteger.valueOf(max)).longValueExact());
            case BigDecimal decimal -> ofDecimal(decimal, min, max);
            case Double _, Float _ -> ofDouble(raw.doubleValue(), min, max);
            default -> OptionalLong.empty();
        };
    }

    private static OptionalLong ofDecimal(BigDecimal value, long min, long max) {
        // only a number with decimal places can have a fraction; one with a large exponent is never written out, only compared with the bounds
        if (value.scale() > 0 && value.stripTrailingZeros().scale() > 0) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(value.max(BigDecimal.valueOf(min)).min(BigDecimal.valueOf(max)).longValueExact());
    }

    private static OptionalLong ofDouble(double value, long min, long max) {
        if (!Double.isFinite(value) || value != Math.rint(value)) {
            return OptionalLong.empty();
        }
        // the conversion to long stops at the ends of long
        return OptionalLong.of(Math.clamp((long) value, min, max));
    }
}
