// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * A code for each of a set of names that were written freely, no two of them the same. The same names give the same codes every time, so a migration that stores them can
 * be run again or checked.
 */
public final class UniqueCodes {
    private UniqueCodes() {
    }

    /**
     * The codes of the names. The plain code of a name is the name in upper case ({@link Locale#ROOT}) with every code point other than {@code A-Z} and {@code 0-9}
     * replaced by one {@code _}. A name gets its plain code when no other name has the same one and it matches {@code valid}. The others get {@code numberedPrefix} followed
     * by 1, 2 and so on, in the order of the set, passing over the codes that names already got. A numbered code is not held against {@code valid}.
     *
     * @param names the names
     * @param valid what a plain code has to match as a whole
     * @param numberedPrefix what a numbered code begins with
     * @return the code of each name, by name in their natural order; unmodifiable
     */
    public static Map<String, String> of(SortedSet<String> names, Pattern valid, String numberedPrefix) {
        Map<String, Integer> uses = new HashMap<>();
        names.forEach(name -> uses.merge(upperCased(name), 1, Integer::sum));
        Map<String, String> codes = new TreeMap<>();
        for (String name : names) {
            String code = upperCased(name);
            if (Integer.valueOf(1).equals(uses.get(code)) && valid.matcher(code).matches()) {
                codes.put(name, code);
            }
        }
        Set<String> taken = new HashSet<>(codes.values());
        int number = 0;
        for (String name : names) {
            if (!codes.containsKey(name)) {
                String code;
                do {
                    number++;
                    code = numberedPrefix + number;
                } while (taken.contains(code));
                codes.put(name, code);
            }
        }
        return Collections.unmodifiableMap(codes);
    }

    private static String upperCased(String name) {
        StringBuilder code = new StringBuilder(name.length());
        name.toUpperCase(Locale.ROOT).codePoints()
                .forEach(c -> code.append(c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' ? (char) c : '_'));
        return code.toString();
    }
}
