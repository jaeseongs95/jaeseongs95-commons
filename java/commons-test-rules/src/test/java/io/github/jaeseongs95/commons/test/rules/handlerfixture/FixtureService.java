// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.handlerfixture;

/**
 * The application service of the planted controller {@link FatHandler}: the architecture rule about handlers is shown to find
 * what it must with this type named as the service type. It exists only for that.
 */
public final class FixtureService {

    public String first(String value) {
        return value;
    }

    public String second(String value) {
        return value;
    }
}
