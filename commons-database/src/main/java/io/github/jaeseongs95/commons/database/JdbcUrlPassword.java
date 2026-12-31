// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The one judgment of whether a JDBC URL carries a password or other direct authentication secret. Credentials belong in a file the settings point at and not in the URL, so every
 * place that takes a user's URL asks this class and they cannot disagree.
 *
 * <p>The URL grammar differs per product, so no list of separators decides; the forms of the products {@link DatabaseProduct} names are what the patterns follow:
 * <ul>
 *   <li>a property naming a direct database authentication password, token, API key, secret, credentials, or client key/wallet password ({@code password}, {@code password1}–{@code password3},
 *       {@code newPassword}, {@code radius_password}, {@code sslpassword}, {@code wallet_password}, {@code seps_wallet_password}, {@code walletPassword}, {@code keyPassword},
 *       {@code keyStorePassword}, {@code keystore_password}, {@code clientKeyPassword}, {@code clientCertificatePassword}, {@code clientCertificateKeyStorePassword}, {@code sslKeyStorePassword},
 *       {@code ssl-keystore-password}, {@code xdevapiSslKeyStorePassword}, {@code websocketPassword}, {@code passwd}, {@code pwd}, {@code passfile}, {@code clientSecret}, {@code AADSecurePrincipalSecret},
 *       {@code keyStoreSecret}, {@code accessToken}, {@code apiKey}, {@code azureCredentials}, {@code credentials}, {@code keyVaultProviderClientKey}, {@code idTokenFile},
 *       {@code token_location}, {@code tokenLocation},
 *       with optional dotted driver prefixes such as {@code oracle.jdbc.*}, {@code oracle.net.*}, or {@code javax.net.ssl.*}) followed by {@code =}, wherever a name can start: after {@code ?}, {@code &},
 *       {@code ;} (SQL Server, H2, MySQL, MariaDB, PostgreSQL) or {@code :} (Db2: {@code jdbc:db2://h:50000/db:password=x;}) or any other character that cannot be part of a name.
 *       Case and blanks around {@code =} do not matter; a truststore integrity property ({@code trustStorePassword}) is not judged here;</li>
 *   <li>URI user information {@code //user:secret@host} (PostgreSQL, MySQL, MariaDB);</li>
 *   <li>Oracle's {@code jdbc:oracle:<driver>:user/secret@...}.</li>
 * </ul>
 */
public final class JdbcUrlPassword {
    private static final Pattern PROPERTY = Pattern.compile(
            "(?i)(?<![\\p{L}\\p{N}_.-])(?:[\\p{L}\\p{N}_-]+\\.)*(?:"
                    + "password[1-3]?"
                    + "|newpassword|radius_password|sslpassword|wallet_password|seps_wallet_password|walletpassword"
                    + "|keypassword|keystorepassword|keystore_password|clientkeypassword|clientcertificatepassword|clientcertificatekeystorepassword"
                    + "|sslkeystorepassword|ssl-keystore-password|xdevapisslkeystorepassword|websocketpassword"
                    + "|passwd|pwd|passfile"
                    + "|clientsecret|aadsecureprincipalsecret|keystoresecret"
                    + "|accesstoken|apikey|azurecredentials|credentials|keyvaultproviderclientkey|idtokenfile|token_location|tokenlocation"
                    + ")\\s*=");
    private static final Pattern ORACLE_USER_SLASH_PASSWORD = Pattern.compile("(?i)^jdbc:oracle:[a-z0-9]+:\\s*(?:\"[^\"]+\"|[^/@\\s:]+)/[^@]+@");

    private JdbcUrlPassword() {
    }

    /**
     * True when the URL holds a password or direct authentication secret in any of the forms above, including percent-encoded and control-character obfuscated forms.
     *
     * @param jdbcUrl the JDBC URL to inspect, or {@code null}
     * @return {@code true} if the URL contains a password or direct authentication secret
     */
    public static boolean carriedBy(@Nullable String jdbcUrl) {
        if (jdbcUrl == null) {
            return false;
        }
        if (matches(jdbcUrl)) {
            return true;
        }
        String decoded = percentDecode(jdbcUrl);
        if (!decoded.equals(jdbcUrl) && matches(decoded)) {
            return true;
        }
        String stripped = stripIsoControl(decoded);
        return !stripped.equals(decoded) && matches(stripped);
    }

    private static boolean matches(String jdbcUrl) {
        return PROPERTY.matcher(jdbcUrl).find() || hasUserInformation(jdbcUrl) || ORACLE_USER_SLASH_PASSWORD.matcher(jdbcUrl).find();
    }

    private static String stripIsoControl(String text) {
        boolean found = false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (Character.isISOControl(cp)) {
                found = true;
                break;
            }
            i += Character.charCount(cp);
        }
        if (!found) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (!Character.isISOControl(cp)) {
                out.appendCodePoint(cp);
            }
            i += Character.charCount(cp);
        }
        return out.toString();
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
                } else if (c == '?' || c == ';' || c == '#' || c == '\r' || c == '\n' || c == '\u0000') {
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
