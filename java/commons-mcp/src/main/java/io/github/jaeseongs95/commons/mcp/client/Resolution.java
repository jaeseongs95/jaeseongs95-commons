// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.client;

import java.util.List;

/** Which namespace of the listed tools holds the required ones ({@link ToolNamespace#resolve}). */
public sealed interface Resolution {

    /**
     * One namespace holds all of the required tools.
     *
     * @param prefix what a server between the client and the tool's server puts in front of each name; empty for none
     * @param listed the names that the server listed
     */
    record Found(String prefix, List<String> listed) implements Resolution {

        /** Keeps its own copy of the names. */
        public Found {
            listed = List.copyOf(listed);
        }

        /**
         * The listed name of a tool.
         *
         * @param name a required name
         * @return the name in this namespace
         */
        public String tool(String name) {
            return prefix + name;
        }
    }

    /**
     * More than one namespace, none of them the empty one, holds all of the required tools.
     *
     * @param prefixes the prefixes, sorted
     */
    record Ambiguous(List<String> prefixes) implements Resolution {

        /** Keeps its own copy of the prefixes. */
        public Ambiguous {
            prefixes = List.copyOf(prefixes);
        }
    }

    /**
     * No namespace holds all of the required tools.
     *
     * @param names the required names that the closest namespace does not have
     */
    record Missing(List<String> names) implements Resolution {

        /** Keeps its own copy of the names. */
        public Missing {
            names = List.copyOf(names);
        }
    }
}
