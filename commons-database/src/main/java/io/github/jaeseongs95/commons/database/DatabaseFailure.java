// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

/**
 * The fixed reason of a {@link DatabaseException}. A product that has reasons of its own keeps them in its own enum and maps these by name; the names are stable and
 * never reused for another meaning.
 */
public enum DatabaseFailure {
    // what the database's answer says (the exception translator)
    STORE_BUSY, STORE_CONFLICT, STORE_UNIQUE_VIOLATION, STORE_TIMEOUT, STORE_RESOURCE_EXHAUSTED, INVALID_INPUT, STORE_RESULT_UNKNOWN, STORE_UNREACHABLE, STORE_FAILURE,
    STORE_POOL_EXHAUSTED, STORE_PREPARING,
    // what a store method refuses
    INTEGRITY_FAILED, STALE_REVISION,
    // the database's configuration, credentials, encoding and clock
    INVALID_DATABASE_CONFIG, DB_DRIVER_NOT_FOUND, DB_DRIVER_REJECTS_URL, UNSUPPORTED_DATABASE_PRODUCT, DATABASE_PRODUCT_REFUSED, DATABASE_PRODUCT_MISMATCH, REMOTE_DB_TLS_NOT_VERIFIED, DB_CREDENTIAL_UNREADABLE,
    DB_ENCODING_MISMATCH, DB_PAGE_SIZE_TOO_SMALL, DB_TIME_ZONE_NOT_UTC,
    // the migrations
    MIGRATION_FAILED, MIGRATION_CHANGED, MIGRATION_MISSING, MIGRATION_OUT_OF_ORDER, MIGRATION_GAP
}
