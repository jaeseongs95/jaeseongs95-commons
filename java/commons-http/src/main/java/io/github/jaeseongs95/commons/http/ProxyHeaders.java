// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The headers that a program between a client and a server passes on. */
public final class ProxyHeaders {

    private static final String CONNECTION = "Connection";

    private ProxyHeaders() {
    }

    /**
     * The headers without those of the one connection: the names the caller excludes, the names that a {@code Connection} header lists, and the pseudo-headers of HTTP/2, whose name
     * begins with a colon. Names are compared without regard to letter case.
     *
     * @param headers the headers with their values
     * @param excluded the names that are never passed on, such as the fixed headers of a connection and the credentials of the caller
     * @return the headers that are passed on, in their order, unmodifiable
     */
    public static Map<String, List<String>> forwardable(Map<String, List<String>> headers, Set<String> excluded) {
        Set<String> left = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        left.addAll(excluded);
        headers.forEach((name, values) -> {
            if (name.equalsIgnoreCase(CONNECTION)) {
                for (String value : values) {
                    for (String token : value.split(",")) {
                        left.add(token.strip());
                    }
                }
            }
        });
        Map<String, List<String>> passed = new LinkedHashMap<>();
        headers.forEach((name, values) -> {
            if (!name.startsWith(":") && !left.contains(name)) {
                passed.put(name, List.copyOf(values));
            }
        });
        return Collections.unmodifiableMap(passed);
    }
}
