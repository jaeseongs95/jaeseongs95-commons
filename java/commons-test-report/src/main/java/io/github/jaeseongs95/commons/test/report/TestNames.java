// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.util.Objects;
import java.util.regex.Pattern;

import io.github.jaeseongs95.commons.base.VisibleText;
import org.jspecify.annotations.Nullable;

/** The names in test results: the name of a test or of a part of its result, and the label that names a suite or an environment. */
public final class TestNames {

    /** The form of a label, such as the name of a suite or of a variant, apart from its length. */
    public static final String LABEL_FORMAT = "[A-Za-z0-9][A-Za-z0-9._-]*";

    /** The name of a test whose own name shows nothing. */
    private static final String UNNAMED = "(unnamed test)";

    private static final Pattern LABEL = Pattern.compile(LABEL_FORMAT);

    private TestNames() {
    }

    /**
     * Whether a text may not be a label: it is not of {@link #LABEL_FORMAT}, or it is longer than the caller allows.
     *
     * @param text the text
     * @param maxLength the most characters, {@link Integer#MAX_VALUE} for no limit
     * @return {@code true} if the text is no label
     */
    public static boolean isInvalidLabel(String text, int maxLength) {
        return text.length() > maxLength || !LABEL.matcher(text).matches();
    }

    /**
     * Whether a name is a name as {@link #clean} writes it, which would not change it.
     *
     * @param name the name
     * @return {@code true} if it is clean
     */
    public static boolean isClean(String name) {
        return Objects.equals(name, clean(name));
    }

    /**
     * The name that a raw name becomes: on one line, in Unicode NFC, without characters that a name may not hold and without invisible edges, however long it is
     * ({@link VisibleText#clean}). A CR LF is one line break.
     *
     * @param raw the raw name, or {@code null}
     * @return the name, {@code (unnamed test)} when nothing visible is left
     */
    public static String clean(@Nullable String raw) {
        String oneBreak = raw == null ? null : raw.replace("\r\n", "\n");
        return Objects.requireNonNullElse(VisibleText.clean(oneBreak, false), UNNAMED);
    }
}
