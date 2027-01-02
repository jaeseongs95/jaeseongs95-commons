// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

/** How the text of a script reaches the database. */
public enum ScriptSpelling {
    /** The caller's placeholders are filled and the script is spelled for the database product ({@link ScriptTranslator}). */
    TRANSLATED,
    /** Only the caller's placeholders are filled: every statement is run as the file has it. */
    AS_WRITTEN
}
