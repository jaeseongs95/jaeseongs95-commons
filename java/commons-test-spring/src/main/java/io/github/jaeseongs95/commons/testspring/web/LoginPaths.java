// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

/**
 * Where the sign-ins of an application are.
 *
 * @param page the login page, whose CSRF token a sign-in sends
 * @param oneTimeToken where the form of a one-time token is posted
 * @param passkeyOptions where the options of a passkey sign-in are asked for
 * @param passkeySignIn where a passkey sign-in is posted
 * @param signedInProbe an address that answers 200 to a signed-in browser and 401 to another
 */
public record LoginPaths(String page, String oneTimeToken, String passkeyOptions, String passkeySignIn, String signedInProbe) {

    /**
     * The paths that Spring Security serves by default, with the login page at {@code /login}.
     *
     * @param signedInProbe an address of the application that only a signed-in browser may ask
     * @return the paths
     */
    public static LoginPaths springDefaults(String signedInProbe) {
        return new LoginPaths("/login", "/login/ott", "/webauthn/authenticate/options", "/login/webauthn", signedInProbe);
    }
}
