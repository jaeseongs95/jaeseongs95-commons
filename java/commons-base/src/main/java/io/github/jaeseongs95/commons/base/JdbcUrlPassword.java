// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The one reading of the passwords and other direct authentication secrets a JDBC URL may carry. Credentials belong in a file the settings point at and not in the URL, so every
 * place that takes or shows a user's URL asks this class and they cannot disagree. The URL grammar differs per product and no list of separators decides, so there are two
 * judgments:
 * <ul>
 *   <li>{@link #carriedBy} refuses what certainly holds a secret, and accepts the normal URLs of the drivers: it is for a setting, where a URL refused for no reason stops a
 *       program that would have worked;</li>
 *   <li>{@link #possiblyCarriedBy} and {@link #mask} take whatever could be a secret for one: they are for a URL given where others can read it (a command line) or shown in a
 *       message, where only what is certainly no secret may pass.</li>
 * </ul>
 *
 * <p>A parameter is secret by the end of its name, read after percent decoding, without case, without the {@code _}, {@code -}, {@code .}, blanks and control characters that
 * drivers join words with, and without the digits that number it: a password or passphrase, a secret, token, credentials, API, access or private key. A private key given as the
 * value is a secret. A name that points at a file of secrets ({@code passfile}, {@code idTokenFile}, {@code token_location}) is refused by {@link #carriedBy} and is no secret to
 * {@link #mask}, as the path of a file is none.
 *
 * <p>User information is {@code //user:secret@host} and Oracle's {@code jdbc:oracle:<type>:user/secret@...}.
 */
public final class JdbcUrlPassword {
    private static final String SCHEME = "jdbc:";
    private static final String ORACLE = "jdbc:oracle:";
    private static final String MASK = "***";
    /**
     * The ends of the names as {@link #readName} reads them. {@code privatekeybase} is the {@code private_key_base64} of Snowflake, {@code keyvaultproviderclientkey} the
     * client secret of Azure Key Vault for SQL Server (its {@code clientKey} is a path), {@code pvtkey} the {@code OAuthPvtKey} of BigQuery.
     */
    private static final List<String> SECRET_NAME_ENDS = List.of("password", "passwd", "pwd", "pass", "passphrase", "passcode",
            "secret", "token", "apikey", "secretkey", "accesskey", "privatekey", "privatekeybase", "pvtkey",
            "keyvaultproviderclientkey", "credentials");
    /** The names that point at a file of secrets: refused in a setting, not hidden in a message. */
    private static final List<String> SECRET_FILE_NAME_ENDS = List.of("passfile", "idtokenfile", "tokenlocation");
    /** The password of a trust store guards the integrity of public certificates, so {@link #carriedBy} does not judge it. */
    private static final List<String> INTEGRITY_NAME_ENDS = List.of("truststorepassword", "trustcertificatekeystorepassword");
    /**
     * Names that only end like a secret and hold none: {@code passcodeInPassword} of Snowflake says where the passcode is, {@code bypass} is a switch,
     * {@code clientCorrelationToken} of Db2 names a client's work in its traces. {@link #carriedBy} alone
     * passes them; {@link #possiblyCarriedBy} and {@link #mask} still take their values for secrets.
     */
    private static final List<String> NO_SECRET_NAME_ENDS = List.of("passcodeinpassword", "bypass", "clientcorrelationtoken");
    private static final String BETWEEN_WORDS = "_-.";
    /** What can stand before a parameter name; only the first three say where its value ends. */
    private static final String BEFORE_A_NAME = "?&;(,=";
    private static final Pattern ORACLE_USER_SLASH_PASSWORD = Pattern.compile("(?i)jdbc:oracle:[a-z0-9]+:\\s*(?:\"[^\"]+\"|[^/@\\s:]+)/[^@]+@");
    /** One host of an authority: a name or a bracketed address, with its port if it has one. */
    private static final Pattern HOST = Pattern.compile("(?:\\[[^\\]]*\\])?[^\\[\\]:@,]*+(?::[0-9]*+)?");

    private JdbcUrlPassword() {
    }

    /** The part of a URL from {@code from} up to, not including, {@code to}. */
    private record Span(int from, int to) {
    }

    /**
     * True when the URL certainly holds a password or direct authentication secret, also a percent-encoded or control-character obfuscated one: a parameter that is secret
     * by its name (a trust store password aside) or points at a file of secrets, wherever a name can start, or a password in the user information.
     *
     * @param jdbcUrl the JDBC URL to inspect, or {@code null}
     * @return {@code true} if the URL contains a password or direct authentication secret
     */
    public static boolean carriedBy(@Nullable String jdbcUrl) {
        if (jdbcUrl == null) {
            return false;
        }
        if (certainly(jdbcUrl)) {
            return true;
        }
        String decoded = percentDecode(jdbcUrl);
        if (!decoded.equals(jdbcUrl) && certainly(decoded)) {
            return true;
        }
        String stripped = stripIsoControl(decoded);
        return !stripped.equals(decoded) && certainly(stripped);
    }

    /**
     * Whether a value is a JDBC URL that may hold a password: a secret parameter, also an empty one, or a user information that could hold a password that is not empty.
     * Everything {@link #mask} hides counts. A value that does not begin with {@code jdbc:} is no JDBC URL.
     *
     * @param value the value to inspect
     * @return {@code true} if it is a JDBC URL that may hold a password
     * @throws NullPointerException when {@code value} is {@code null}
     */
    public static boolean possiblyCarriedBy(String value) {
        Objects.requireNonNull(value, "value");
        return value.regionMatches(true, start(value), SCHEME, 0, SCHEME.length())
                && (!parameters(value).isEmpty() || hasUserSecret(value) || hidesObfuscated(value));
    }

    /**
     * The URL with every secret replaced by {@code ***}, to show it. Only what is certainly no secret is shown; where the reading is in doubt, the whole of the doubtful
     * part is taken as secret. Credentials end at the last {@code @} of the URL, as a password may hold any character, and a user name is shown only when it is a plain name
     * followed by the separator of its password. A parameter's value ends at the delimiter of its form ({@code &} in a query, {@code ;} in a property list); where the
     * form or the end is not certain, all that follows is secret.
     *
     * @param url the URL
     * @return the URL as it may be shown
     * @throws NullPointerException when {@code url} is {@code null}
     */
    public static String mask(String url) {
        Objects.requireNonNull(url, "url");
        if (hidesObfuscated(url)) {
            return url.substring(0, credentialsStart(url, start(url), false)) + MASK;
        }
        List<Span> secrets = new ArrayList<>(parameters(url));
        userInfo(url).ifPresent(secrets::add);
        secrets.sort(Comparator.comparingInt(Span::from));
        StringBuilder shown = new StringBuilder(url.length());
        int copied = 0;
        boolean masked = false;
        for (Span secret : secrets) {
            // one that begins inside what is already masked only makes the masked part longer
            if (!masked || secret.from() > copied) {
                shown.append(url, copied, secret.from()).append(MASK);
                masked = true;
            }
            copied = Math.max(copied, secret.to());
        }
        return shown.append(url, copied, url.length()).toString();
    }

    /**
     * Whether the URL, once decoded and rid of control characters, shows a secret that it does not show as written. A user information that only the decoding makes does not
     * count where the authority as written is a list of hosts without an encoded {@code @}: the {@code %40} then stands in a path or a parameter, and the colon that the
     * decoded reading takes for the separator of a password is the one of a port.
     */
    private static boolean hidesObfuscated(String url) {
        String reading = stripIsoControl(percentDecode(url));
        return !reading.equals(url) && (parameters(reading).size() > parameters(url).size()
                || hasUserSecret(reading) && !hasUserSecret(url) && !hasPlainHosts(url));
    }

    private static boolean hasPlainHosts(String url) {
        int from = authorityStart(url, start(url));
        if (from < 0) {
            return false;
        }
        String authority = url.substring(from, authorityEnd(url, from));
        return !authority.contains("%40") && isHostList(authority);
    }

    /** Where an authority that starts at {@code from} ends. */
    private static int authorityEnd(String url, int from) {
        int end = from;
        while (end < url.length() && "/?;#\r\n\u0000".indexOf(url.charAt(end)) < 0) {
            end++;
        }
        return end;
    }

    /** Whether what stands behind the last {@code @} of an authority is a list of hosts. */
    private static boolean isHostList(String authority) {
        for (String host : authority.substring(authority.lastIndexOf('@') + 1).split(",", -1)) {
            if (!HOST.matcher(host).matches()) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasUserSecret(String url) {
        return userInfo(url).filter(secret -> secret.from() < secret.to()).isPresent();
    }

    private static boolean certainly(String url) {
        Matcher oracle = ORACLE_USER_SLASH_PASSWORD.matcher(url).region(start(url), url.length());
        return namesASecret(url) || hasUserInformation(url) || hasUserInformationBeforeNoHost(url) || oracle.lookingAt();
    }

    private static boolean namesASecret(String url) {
        int before = -1;
        for (int at = 0; at < url.length(); at++) {
            char c = url.charAt(at);
            if (c == '=') {
                String name = readName(url.substring(before + 1, at));
                if (endsWithAny(name, SECRET_FILE_NAME_ENDS)
                        || endsWithAny(name, SECRET_NAME_ENDS) && !endsWithAny(name, INTEGRITY_NAME_ENDS) && !endsWithAny(name, NO_SECRET_NAME_ENDS)) {
                    return true;
                }
            }
            if (BEFORE_A_NAME.indexOf(c) >= 0) {
                before = at;
            }
        }
        return false;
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

    /**
     * A password may hold the characters that end an authority. Where what stands before the first of them is no list of hosts, as in {@code //user:my?secret@host} it is
     * not, an {@code @} behind it ends a user information. An authority that is a list of hosts is left as it is, so that an {@code @} in a parameter refuses nothing.
     */
    private static boolean hasUserInformationBeforeNoHost(String url) {
        int from = authorityStart(url, start(url));
        if (from < 0) {
            return false;
        }
        int end = authorityEnd(url, from);
        return !isHostList(url.substring(from, end)) && url.indexOf('@', end) >= 0;
    }

    /** Where the authority of {@code scheme://} starts, or -1. Oracle has none: a "//" behind its user name is not the one of an authority. */
    private static int authorityStart(String url, int start) {
        if (url.regionMatches(true, start, ORACLE, 0, ORACLE.length())) {
            return -1;
        }
        int scheme = start;
        while (scheme < url.length() && isSchemeCharacter(url.charAt(scheme))) {
            scheme++;
        }
        return scheme > start && url.charAt(scheme - 1) == ':' && url.startsWith("//", scheme) ? scheme + 2 : -1;
    }

    /** Behind the blanks and control characters that a URL may begin with. */
    private static int start(String url) {
        int at = 0;
        while (at < url.length() && VisibleText.isBlankOrControl(url.charAt(at))) {
            at++;
        }
        return at;
    }

    private static Optional<Span> userInfo(String url) {
        int last = url.lastIndexOf('@');
        if (last < 0) {
            return Optional.empty();
        }
        int start = start(url);
        int authority = authorityStart(url, start);
        if (authority >= 0) {
            return authorityUserInfo(url, authority, last);
        }
        boolean oracle = url.regionMatches(true, start, ORACLE, 0, ORACLE.length());
        int from = credentialsStart(url, start, oracle);
        if (last < from) {
            // the last @ stands inside the scheme, so nothing before it can be told apart
            return Optional.of(new Span(start, last));
        }
        int name = nameEnd(url, from, last);
        if (oracle && name > from && name < last && url.charAt(name) == '/') {
            return Optional.of(new Span(name + 1, last));
        }
        // a plain name alone is an Oracle user without a password
        boolean none = from == last || oracle && name == last;
        return none ? Optional.empty() : Optional.of(new Span(from, last));
    }

    /** The user information of {@code scheme://}, which starts at {@code from}. */
    private static Optional<Span> authorityUserInfo(String url, int from, int last) {
        if (last < from) {
            return Optional.of(new Span(0, last));
        }
        int name = nameEnd(url, from, last);
        if (name == last) {
            return Optional.empty();
        }
        if (name > from && url.charAt(name) == ':') {
            return Optional.of(new Span(name + 1, last));
        }
        return isInAParameter(url, from, last) ? Optional.empty() : Optional.of(new Span(from, last));
    }

    /** Where the credentials of a URL without an authority start: behind {@code jdbc:oracle:<type>:} or {@code jdbc:<name>:}. */
    private static int credentialsStart(String url, int start, boolean oracle) {
        if (!url.regionMatches(true, start, SCHEME, 0, SCHEME.length())) {
            return start;
        }
        int from = oracle ? start + ORACLE.length() : start + SCHEME.length();
        int end = nameEnd(url, from, url.length());
        return end < url.length() && url.charAt(end) == ':' ? end + 1 : from;
    }

    private static boolean isSchemeCharacter(char c) {
        return Character.isLetterOrDigit(c) || "+._-:".indexOf(c) >= 0;
    }

    /** The end of the plain name that starts at {@code from}. */
    private static int nameEnd(String url, int from, int to) {
        int at = from;
        while (at < to && (Character.isLetterOrDigit(url.charAt(at)) || "_.-$#".indexOf(url.charAt(at)) >= 0)) {
            at++;
        }
        return at;
    }

    /**
     * Whether the {@code @} at {@code last} certainly belongs to the value of a parameter: there is no colon before it, which could separate a user name from a password,
     * and a parameter with its equals sign has begun.
     */
    private static boolean isInAParameter(String url, int from, int last) {
        int delimiter = -1;
        boolean equals = false;
        for (int at = from; at < last; at++) {
            char c = url.charAt(at);
            if (c == ':' || c == '@') {
                return false;
            }
            if (c == '?' || c == '&' || c == ';') {
                delimiter = at;
                equals = false;
            } else if (c == '=') {
                equals = true;
            }
        }
        return delimiter >= 0 && equals;
    }

    /** The values of the secret parameters. */
    private static List<Span> parameters(String url) {
        List<Span> values = new ArrayList<>();
        int query = url.indexOf('?');
        int before = -1;
        int at = 0;
        while (at < url.length()) {
            char c = url.charAt(at);
            if (c == '=' && endsWithAny(readName(url.substring(before + 1, at)), SECRET_NAME_ENDS)) {
                int from = at + 1;
                // only plain spaces are shown: anything else behind the equals sign may be the password's own
                while (url.startsWith(" ", from)) {
                    from++;
                }
                int to = valueEnd(url, from, delimiter(url, before, query));
                values.add(new Span(from, to));
                // the delimiter that ends the value is read next, as what stands before the following name
                at = to;
                before = to - 1;
                continue;
            }
            if (BEFORE_A_NAME.indexOf(c) >= 0) {
                before = at;
            }
            at++;
        }
        return values;
    }

    private static boolean endsWithAny(String name, List<String> ends) {
        return ends.stream().anyMatch(name::endsWith);
    }

    private static String readName(String written) {
        String name = decodedName(written);
        StringBuilder words = new StringBuilder(name.length());
        for (int at = 0; at < name.length(); at++) {
            char c = name.charAt(at);
            if (BETWEEN_WORDS.indexOf(c) < 0 && !VisibleText.isBlankOrControl(c)) {
                words.append(c);
            }
        }
        int end = words.length();
        while (end > 0 && Character.isDigit(words.charAt(end - 1))) {
            end--;
        }
        return words.substring(0, end).toLowerCase(Locale.ROOT);
    }

    /** Percent decoding of a name in one pass, also of what was encoded more than once. */
    private static String decodedName(String written) {
        StringBuilder name = new StringBuilder(written.length());
        for (int i = 0; i < written.length(); i++) {
            name.append(written.charAt(i) == '+' ? ' ' : written.charAt(i));
            int at = name.length() - 3;
            while (at >= 0 && name.charAt(at) == '%') {
                int high = Character.digit(name.charAt(at + 1), 16);
                int low = Character.digit(name.charAt(at + 2), 16);
                if (high < 0 || low < 0) {
                    break;
                }
                name.setLength(at);
                name.append((char) (high * 16 + low));
                at = name.length() - 3;
            }
        }
        return name.toString();
    }

    /**
     * What ends the value of the parameter that stands behind {@code before}: {@code &} in a query, {@code ;} in a property list without a query, and 0 where neither is
     * certain.
     */
    private static char delimiter(String url, int before, int query) {
        if (before < 0) {
            return 0;
        }
        char introducer = url.charAt(before);
        if (introducer == '?' || introducer == '&' && query >= 0 && query < before) {
            return '&';
        }
        return introducer == ';' && (query < 0 || query > before) ? ';' : 0;
    }

    /**
     * Where the value that starts at {@code start} ends: at the next {@code delimiter}. In a value that starts with a brace, as SQL Server allows, a delimiter between
     * braces is part of the password, and so is all that follows the closing brace up to the delimiter. A quoted value and an escaped delimiter have no certain end, so
     * they reach the end of the URL.
     */
    private static int valueEnd(String url, int start, char delimiter) {
        int first = start;
        while (first < url.length() && VisibleText.isBlankOrControl(url.charAt(first))) {
            first++;
        }
        if (delimiter == 0 || url.startsWith("\"", first) || url.startsWith("'", first)) {
            return url.length();
        }
        boolean braced = url.startsWith("{", first);
        int at = start;
        while (at < url.length() && url.charAt(at) != delimiter) {
            at = braced && url.charAt(at) == '{' ? afterBraces(url, at) : at + 1;
        }
        return at > start && at < url.length() && url.charAt(at - 1) == '\\' ? url.length() : at;
    }

    /** Behind the closing brace of the group at {@code open} (two closing braces stand for one inside), or the end. */
    private static int afterBraces(String url, int open) {
        int close = url.indexOf('}', open + 1);
        while (close >= 0 && url.startsWith("}", close + 1)) {
            close = url.indexOf('}', close + 2);
        }
        return close < 0 ? url.length() : close + 1;
    }

    private static String stripIsoControl(String text) {
        if (text.codePoints().noneMatch(Character::isISOControl)) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().filter(cp -> !Character.isISOControl(cp)).forEach(out::appendCodePoint);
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
}
