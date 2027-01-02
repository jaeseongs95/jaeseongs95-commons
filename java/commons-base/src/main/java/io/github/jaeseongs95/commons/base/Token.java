// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

/** A constant of a closed set that has a wire token: the text an external contract uses for it. {@link Tokens} reads such texts. */
public interface Token {

    /**
     * The wire token of the constant.
     *
     * @return the token
     */
    String token();
}
