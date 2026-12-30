// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The one judgment of whether a JDBC URL carries a password. A password belongs in a file the settings point at and not in the URL, so every place that takes
 * a user's URL asks this class and they cannot disagree.
 *
 * <p>The URL grammar differs per product, so no list of separators decides; the forms of the products {@link DatabaseProduct} names are what the patterns follow:
 * <ul>
 *   <li>a property named {@code password}, {@code passwd}, {@code pwd} (or {@code passfile}, the file a driver reads it from) followed by {@code =}, wherever a name can start: after
 *       {@code ?}, {@code &}, {@code ;} (SQL Server, H2, MySQL, MariaDB, PostgreSQL) or {@code :} (Db2: {@code jdbc:db2://h:50000/db:password=x;}) or any other character that
 *       cannot be part of a name. Case and blanks around the name do not matter;</li>
 *   <li>URI user information {@code //user:secret@host} (PostgreSQL, MySQL, MariaDB);</li>
 *   <li>Oracle's {@code jdbc:oracle:<driver>:user/secret@...}.</li>
 * </ul>
 * A name that only ends in one of those words ({@code trustStorePassword}) is another property and is not judged here.
 */
public final class JdbcUrlPassword {
    private static final Pattern PROPERTY = Pattern.compile(
            "(?i)(?<![\\p{L}\\p{N}_])(?:password[1-3]?|newpassword|radius_password|clientsecret|passwd|pwd|passfile)\\s*=");
    private static final Pattern ORACLE_USER_SLASH_PASSWORD = Pattern.compile("(?i)^jdbc:oracle:[a-z0-9]+:(?:\"[^\"]+\"|[^/@\\s:]+)/[^@]+@");

    private JdbcUrlPassword() {
    }

    /**
     * True when the URL holds a password in any of the forms above, including percent-encoded forms.
     *
     * @param jdbcUrl the JDBC URL to inspect, or {@code null}
     * @return {@code true} if the URL contains a password
     */
    public static boolean carriedBy(@Nullable String jdbcUrl) {
        if (jdbcUrl == null) {
            return false;
        }
        if (matches(jdbcUrl)) {
            return true;
        }
        String decoded = percentDecode(jdbcUrl);
        return !decoded.equals(jdbcUrl) && matches(decoded);
    }

    private static boolean matches(String jdbcUrl) {
        return PROPERTY.matcher(jdbcUrl).find() || hasUserInformation(jdbcUrl) || ORACLE_USER_SLASH_PASSWORD.matcher(jdbcUrl).find();
    }

    private static String percentDecode(String raw) {
        if (raw.indexOf('%') < 0) {
            return raw;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '%' && i + 2 < raw.length()) {
                int hi = Character.digit(raw.charAt(i + 1), 16);
                int lo = Character.digit(raw.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    out.write((hi << 4) | lo);
                    i += 2;
                    continue;
                }
            }
            if (Character.isHighSurrogate(c) && i + 1 < raw.length() && Character.isLowSurrogate(raw.charAt(i + 1))) {
                int codePoint = Character.toCodePoint(c, raw.charAt(++i));
                byte[] encoded = Character.toString(codePoint).getBytes(StandardCharsets.UTF_8);
                out.write(encoded, 0, encoded.length);
            } else {
                byte[] encoded = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                out.write(encoded, 0, encoded.length);
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static boolean hasUserInformation(String url) {
        int slashRun = 0;
        boolean seenAuthority = false;
        boolean inAuthority = false;
        boolean hasColon = false;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/') {
                slashRun++;
                if (slashRun == 2 && !seenAuthority) {
                    inAuthority = true;
                    seenAuthority = true;
                } else {
                    inAuthority = false;
                }
                hasColon = false;
            } else {
                slashRun = 0;
                if (c == '@') {
                    if (inAuthority && hasColon) {
                        return true;
                    }
                    inAuthority = false;
                } else if (c == '?' || c == ';' || c == '#' || c == ' ' || (c >= '\t' && c <= '\r')) {
                    inAuthority = false;
                    hasColon = false;
                } else if (c == ':' && inAuthority) {
                    hasColon = true;
                }
            }
        }
        return false;
    }
}
