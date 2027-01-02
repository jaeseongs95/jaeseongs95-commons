// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import io.github.jaeseongs95.commons.base.Token;

/** The kind of device a page is made for. */
public enum DeviceClass implements Token {
    /** A phone. */
    PHONE("phone"),
    /** A tablet. */
    TABLET("tablet"),
    /** A computer with a large screen. */
    DESKTOP("desktop");

    private final String token;

    DeviceClass(String token) {
        this.token = token;
    }

    /**
     * The text of the kind, as the cookie of {@link DevicePreference} holds it.
     *
     * @return {@code phone}, {@code tablet} or {@code desktop}
     */
    @Override
    public String token() {
        return token;
    }
}
