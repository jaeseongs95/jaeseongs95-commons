// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

/** One tool of a server as one class: each implementation declares exactly one tool, named by {@link #toolName()}. */
public interface ToolAdapter {

    /**
     * The name of the tool.
     *
     * @return the name
     */
    String toolName();
}
