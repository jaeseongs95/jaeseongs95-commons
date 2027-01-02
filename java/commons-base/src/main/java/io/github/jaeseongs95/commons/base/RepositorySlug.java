// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The one form of a repository of a code host, {@code owner/name}: two parts of 1 to 100 ASCII letters, digits, {@code _}, {@code .} or {@code -}. The value becomes two segments
 * of the path of a URL, so a part that is {@code .} and two dots in a row, which would name another path of the host, are refused.
 */
public final class RepositorySlug {
    private static final String SEGMENT = "(?!\\.(?:/|$))[A-Za-z0-9_.-]{1,100}";
    private static final Pattern FORM = Pattern.compile("(?!.*\\.\\.)" + SEGMENT + "/" + SEGMENT);
    /** No repository is longer, so a longer text is refused before it is matched. */
    private static final int MAX_LENGTH = 201;

    private RepositorySlug() {
    }

    /**
     * Whether {@code value} is a repository.
     *
     * @param value the candidate, or {@code null}
     * @return {@code true} when it is {@code owner/name} of plain characters, with no part that is {@code .} and no {@code ..}
     */
    public static boolean isValid(@Nullable String value) {
        return value != null && value.length() <= MAX_LENGTH && FORM.matcher(value).matches();
    }

    /**
     * The value when it is a repository.
     *
     * @param value the candidate
     * @return {@code value}
     * @throws IllegalArgumentException when it is not one; the message does not repeat the value
     */
    public static String require(String value) {
        if (!isValid(value)) {
            throw new IllegalArgumentException("the repository must have the form owner/name");
        }
        return value;
    }
}
