// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.service;

import java.util.List;
import java.util.regex.Pattern;

/** The one rule for the names of services and units that are handed to a tool. */
final class ServiceNames {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.@-]{0,255}");

    private ServiceNames() {
    }

    static String require(String name) {
        if (!NAME.matcher(name).matches()) {
            // the name is not repeated: it may hold characters that a terminal acts on
            throw new IllegalArgumentException("invalid service name");
        }
        return name;
    }

    static List<String> requireAll(List<String> names) {
        List<String> copy = List.copyOf(names);
        copy.forEach(ServiceNames::require);
        return copy;
    }
}
