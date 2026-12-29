// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import java.security.SecureRandom;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.SqlParameterValue;

import io.github.jaeseongs95.commons.base.Timestamps;

/**
 * The value formats that stores and their services share. A time is a UTC ISO text of fixed width outside the database (what a service hands in and gets
 * back) and a {@code TIMESTAMP} value inside it; {@link Timestamps} is the only conversion between them and this class only adapts it to JDBC.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StoredValues {
    /**
     * Statement parameters with every enum bound as VARCHAR, so the column holds the constant's name (what Spring Data JDBC does: "Enums get
     * mapped to their names"). JdbcClient itself binds a bare enum to nothing the PostgreSQL driver can type.
     * Reading needs no help: Spring's conversion service turns the name back into the constant.
     */
    public static @Nullable Object[] bind(@Nullable Object... params) {
        @Nullable Object[] bound = new @Nullable Object[params.length];
        for (int i = 0; i < params.length; i++) {
            bound[i] = switch (params[i]) {
                case Enum<?> name -> new SqlParameterValue(Types.VARCHAR, name);
                case Instant time -> Timestamps.toTimestamp(time); // an instant is always a TIMESTAMP value, never the JVM zone's java.sql.Timestamp
                case UUID id -> id.toString(); // a UUID column is CHAR(36) holding the text form: the driver would send a UUID typed as uuid, which is PostgreSQL's alone
                case null, default -> params[i];
            };
        }
        return bound;
    }

    /** Millisecond ISO text with a fixed pattern. {@code Instant.toString()} would drop zero milliseconds. */
    public static String iso(long epochMillis) {
        return Timestamps.format(Instant.ofEpochMilli(epochMillis));
    }

    /** The epoch milliseconds of a time given as ISO text. */
    public static long parseIso(String value) {
        return Timestamps.parse(value).toEpochMilli();
    }

    /** The {@code TIMESTAMP} value of a time given as ISO text; null stays null. */
    public static @Nullable LocalDateTime ts(@Nullable String iso) {
        return iso == null ? null : Timestamps.toTimestamp(iso);
    }

    /** The {@code TIMESTAMP} value of an instant in epoch milliseconds. */
    public static LocalDateTime ts(long epochMillis) {
        return Timestamps.toTimestamp(Instant.ofEpochMilli(epochMillis));
    }

    /** The {@code TIMESTAMP} value of an instant. */
    public static LocalDateTime ts(Instant instant) {
        return Timestamps.toTimestamp(instant);
    }

    /** A nullable {@code TIMESTAMP} value (what a row record's {@link LocalDateTime} component holds) as ISO text. The JVM's zone takes no part. */
    public static @Nullable String isoOrNull(@Nullable LocalDateTime value) {
        return value == null ? null : Timestamps.format(value);
    }

    /** The instant of a time given as ISO text, as a repository takes it (its converter writes the UTC fields to the millisecond); null stays null. */
    public static @Nullable Instant instant(@Nullable String iso) {
        return iso == null ? null : Timestamps.parse(iso);
    }

    /** A nullable instant (what a repository row holds for a {@code TIMESTAMP}) as ISO text. */
    public static @Nullable String isoOrNull(@Nullable Instant value) {
        return value == null ? null : Timestamps.format(value);
    }

    /** {@code bytes} random bytes from the application's one {@link SecureRandom}, in hex. */
    public static String randomHex(SecureRandom random, int bytes) {
        return HexFormat.of().formatHex(randomBytes(random, bytes));
    }

    /** {@code bytes} random bytes from the application's one {@link SecureRandom}, in unpadded base64url. */
    public static String randomBase64Url(SecureRandom random, int bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(random, bytes));
    }

    private static byte[] randomBytes(SecureRandom random, int bytes) {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return value;
    }
}
