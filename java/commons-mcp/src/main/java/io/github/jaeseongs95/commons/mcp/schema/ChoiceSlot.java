// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.schema;

import java.util.List;

/**
 * An argument of a tool that holds a value of a closed set. A value that the tool reads itself is not checked before the tool runs, and the schema names the values
 * as examples.
 *
 * @param parameter the parameter of the tool
 * @param path the place of the value in the input schema ({@link SlotPath}: an array item ends in {@code []}, a variant of a union is named after it)
 * @param values the allowed values
 * @param readByTheTool whether the tool reads the value itself
 */
public record ChoiceSlot(String parameter, String path, List<String> values, boolean readByTheTool) {

    /** Keeps its own copy of the values. */
    public ChoiceSlot {
        values = List.copyOf(values);
    }
}
