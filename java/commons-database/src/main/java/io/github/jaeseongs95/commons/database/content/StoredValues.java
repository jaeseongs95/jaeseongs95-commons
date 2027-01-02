// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import java.security.SecureRandom;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.SqlParameterValue;

import io.github.jaeseongs95.commons.base.Timestamps;

/**
 * The value formats that stores and their services share. A time is a UTC ISO text of fixed width outside the database (what a service hands in and gets
 * back) and a {@code TIMESTAMP} value inside it; {@link Timestamps} is the only conversion between them and this class only adapts it to JDBC.
 */
public final class StoredValues {
    private static final Timestamps MILLIS = new Timestamps(ChronoUnit.MILLIS);

    private StoredValues() {
    }

    /**
     * Statement parameters with every enum bound as VARCHAR using {@link Enum#name()}, so the column holds the constant's name (what Spring Data JDBC does: "Enums get
     * mapped to their names"). JdbcClient itself binds a bare enum to nothing the PostgreSQL driver can type.
     * Reading needs no help: Spring's conversion service turns the name back into the constant.
     *
     * @param params the statement parameters to adapt
     * @return the bound parameter array
     */
    public static @Nullable Object[] bind(@Nullable Object... params) {
        @Nullable Object[] bound = new @Nullable Object[params.length];
        for (int i = 0; i < params.length; i++) {
            bound[i] = switch (params[i]) {
                case Enum<?> name -> new SqlParameterValue(Types.VARCHAR, name.name());
                case Instant time -> MILLIS.toTimestamp(time); // an instant is always a TIMESTAMP value, never the JVM zone's java.sql.Timestamp
                case UUID id -> id.toString(); // a UUID column is CHAR(36) holding the text form: the driver would send a UUID typed as uuid, which is PostgreSQL's alone
                case null, default -> params[i];
            };
        }
        return bound;
    }

    /**
     * Millisecond ISO text with a fixed pattern. {@code Instant.toString()} would drop zero milliseconds.
     *
     * @param epochMillis the epoch milliseconds
     * @return the formatted UTC ISO timestamp
     */
    public static String iso(long epochMillis) {
        return MILLIS.format(Instant.ofEpochMilli(epochMillis));
    }

    /**
     * The epoch milliseconds of a time given as ISO text.
     *
     * @param value the UTC ISO timestamp text
     * @return epoch milliseconds
     */
    public static long parseIso(String value) {
        return Timestamps.parse(value).toEpochMilli();
    }

    /**
     * The {@code TIMESTAMP} value of a time given as ISO text; null stays null.
     *
     * @param iso the UTC ISO timestamp text, or {@code null}
     * @return the UTC {@link LocalDateTime}, or {@code null}
     */
    public static @Nullable LocalDateTime ts(@Nullable String iso) {
        return iso == null ? null : MILLIS.toTimestamp(iso);
    }

    /**
     * The {@code TIMESTAMP} value of an instant in epoch milliseconds.
     *
     * @param epochMillis the epoch milliseconds
     * @return the UTC {@link LocalDateTime}
     */
    public static LocalDateTime ts(long epochMillis) {
        return MILLIS.toTimestamp(Instant.ofEpochMilli(epochMillis));
    }

    /**
     * The {@code TIMESTAMP} value of an instant.
     *
     * @param instant the instant
     * @return the UTC {@link LocalDateTime}
     */
    public static LocalDateTime ts(Instant instant) {
        return MILLIS.toTimestamp(instant);
    }

    /**
     * A nullable {@code TIMESTAMP} value (what a row record's {@link LocalDateTime} component holds) as ISO text. The JVM's zone takes no part.
     *
     * @param value the UTC {@link LocalDateTime}, or {@code null}
     * @return the formatted UTC ISO timestamp, or {@code null}
     */
    public static @Nullable String isoOrNull(@Nullable LocalDateTime value) {
        return value == null ? null : MILLIS.format(value);
    }

    /**
     * The instant of a time given as ISO text, as a repository takes it (its converter writes the UTC fields to the millisecond); null stays null.
     *
     * @param iso the UTC ISO timestamp text, or {@code null}
     * @return the parsed {@link Instant}, or {@code null}
     */
    public static @Nullable Instant instant(@Nullable String iso) {
        return iso == null ? null : Timestamps.parse(iso);
    }

    /**
     * A nullable instant (what a repository row holds for a {@code TIMESTAMP}) as ISO text.
     *
     * @param value the instant, or {@code null}
     * @return the formatted UTC ISO timestamp, or {@code null}
     */
    public static @Nullable String isoOrNull(@Nullable Instant value) {
        return value == null ? null : MILLIS.format(value);
    }

    /**
     * {@code bytes} random bytes from the application's one {@link SecureRandom}, in lowercase hex.
     *
     * @param random the random source (must not be {@code null})
     * @param bytes the number of random bytes (must be greater than 0)
     * @return lowercase hexadecimal representation
     * @throws IllegalArgumentException if {@code random} is {@code null} or {@code bytes <= 0}
     */
    public static String randomHex(SecureRandom random, int bytes) {
        return HexFormat.of().formatHex(randomBytes(random, bytes));
    }

    /**
     * {@code bytes} random bytes from the application's one {@link SecureRandom}, in unpadded base64url.
     *
     * @param random the random source (must not be {@code null})
     * @param bytes the number of random bytes (must be greater than 0)
     * @return unpadded base64url representation
     * @throws IllegalArgumentException if {@code random} is {@code null} or {@code bytes <= 0}
     */
    public static String randomBase64Url(SecureRandom random, int bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(random, bytes));
    }

    private static byte[] randomBytes(@Nullable SecureRandom random, int bytes) {
        if (random == null) {
            throw new IllegalArgumentException("random must not be null.");
        }
        if (bytes <= 0) {
            throw new IllegalArgumentException("bytes must be positive: " + bytes);
        }
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return value;
    }
}
