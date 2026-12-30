// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Heap sizes in MiB: reading a size given to the build, and the maximum heap of the running JVM.
 *
 * <p>A size such as {@code 512m} or {@code 1g} is read with the JVM's suffix rules (k, m, g; no suffix is bytes): neither the JDK nor Gradle's public API has a parser for it.
 */
public final class HeapBudget {

    private static final Pattern SIZE = Pattern.compile("(\\d+)([kKmMgG]?)");
    private static final long MIB = 1024L * 1024L;

    private HeapBudget() {
    }

    /**
     * Parses a JVM heap size string (bytes, {@code k}, {@code m}, or {@code g}, case-insensitive) into MiB, rounded up.
     *
     * @param size a non-null heap size string such as {@code 512m} or {@code 2g}
     * @return the size in MiB, rounded up
     * @throws NullPointerException if {@code size} is {@code null}
     * @throws IllegalArgumentException if {@code size} is not a valid JVM size string or overflows {@code long} MiB
     */
    public static long parseMiB(String size) {
        Objects.requireNonNull(size, "size");
        Matcher match = SIZE.matcher(size.trim());
        if (!match.matches()) {
            throw new IllegalArgumentException("'" + size + "' is not a size such as 512m or 1g");
        }
        try {
            long value = Long.parseLong(match.group(1));
            return switch (match.group(2).toLowerCase(Locale.ROOT)) {
                case "g" -> Math.multiplyExact(value, 1024L);
                case "m" -> value;
                case "k" -> (value / 1024L) + (value % 1024L == 0L ? 0L : 1L);
                default -> (value / MIB) + (value % MIB == 0L ? 0L : 1L);
            };
        } catch (NumberFormatException | ArithmeticException overflow) {
            throw new IllegalArgumentException("'" + size + "' is too large for a heap size in MiB", overflow);
        }
    }

    /**
     * Returns the real maximum heap of the current JVM (what {@code -Xmx} resolved to), in MiB, rounded up.
     *
     * @return the current JVM's maximum heap in MiB
     */
    public static long currentJvmMiB() {
        long max = Runtime.getRuntime().maxMemory();
        return (max / MIB) + (max % MIB == 0L ? 0L : 1L);
    }
}
