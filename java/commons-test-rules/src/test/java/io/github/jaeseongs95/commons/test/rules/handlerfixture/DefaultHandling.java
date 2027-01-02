// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.handlerfixture;

/** A handler method that an interface brings to the handler class. */
public interface DefaultHandling {

    default String twice(FixtureService service, String value) {
        return service.second(service.first(value));
    }
}
