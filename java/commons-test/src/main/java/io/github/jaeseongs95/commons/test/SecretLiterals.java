// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds text that looks like a secret, for a test of files that must hold none. */
public final class SecretLiterals {

    private static final int SHORTEST = 32;
    private static final Pattern HEX_TOKEN = Pattern.compile("[0-9A-Fa-f]{32,}");
    private static final Pattern BASE64_RUN = Pattern.compile("[A-Za-z0-9+/=_-]{32,}");
    /** A JDBC URL or a DSN with the password in it, or a setting named password that has a value. */
    private static final Pattern DSN_WITH_PASSWORD = Pattern.compile(
            "(?i)jdbc:[a-z0-9]+:(//)?[^\\s'\"]*[?&;](password|pwd)=|://[^/\\s:@'\"]+:[^/\\s@'\"]+@|\\bpassword\\s*[:=]\\s*[^\\s#'\"]+");

    private SecretLiterals() {
    }

    /**
     * Whether the text holds a string of 32 or more hexadecimal characters, one of 32 or more base64 (or base64url) characters with a digit and both letter cases, a JDBC
     * URL or DSN with a password, or a setting named {@code password} with a value.
     *
     * @param content the text
     * @return whether something in it looks like a secret
     */
    public static boolean looksLikeSecret(String content) {
        if (HEX_TOKEN.matcher(content).find() || DSN_WITH_PASSWORD.matcher(content).find()) {
            return true;
        }
        Matcher run = BASE64_RUN.matcher(content);
        while (run.find()) {
            if (isBase64Token(run.group())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBase64Token(String run) {
        int end = run.length();
        while (end > 0 && run.charAt(end - 1) == '=') {
            end--;
        }
        if (run.length() - end > 2 || end < SHORTEST) {
            return false;
        }
        boolean digit = false;
        boolean upper = false;
        boolean lower = false;
        for (int i = 0; i < end; i++) {
            char c = run.charAt(i);
            if (c == '=') {
                return false;
            }
            digit |= c >= '0' && c <= '9';
            upper |= c >= 'A' && c <= 'Z';
            lower |= c >= 'a' && c <= 'z';
        }
        return digit && upper && lower;
    }
}
