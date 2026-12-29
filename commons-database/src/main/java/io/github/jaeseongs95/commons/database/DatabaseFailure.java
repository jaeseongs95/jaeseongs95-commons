// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

/**
 * The fixed reason of a {@link DatabaseException}. A product that has reasons of its own keeps them in its own enum and maps these by name; the names are stable and
 * never reused for another meaning.
 */
public enum DatabaseFailure {
    // what the database's answer says (the exception translator)
    /** A required lock was not available. */
    STORE_BUSY,
    /** The statement conflicted with another transaction (serialization failure or deadlock victim). */
    STORE_CONFLICT,
    /** A unique key or primary key constraint was violated. */
    STORE_UNIQUE_VIOLATION,
    /** The statement or transaction exceeded its time limit. */
    STORE_TIMEOUT,
    /** The database ran out of storage space or memory. */
    STORE_RESOURCE_EXHAUSTED,
    /** A value or constraint violation prevented the database from storing the input. */
    INVALID_INPUT,
    /** The connection was lost while committing, leaving the transaction outcome unknown. */
    STORE_RESULT_UNKNOWN,
    /** The database could not be reached or the connection was lost before commit. */
    STORE_UNREACHABLE,
    /** An unclassified database statement failure occurred. */
    STORE_FAILURE,
    /** No connection became available from the pool before the borrow timeout expired. */
    STORE_POOL_EXHAUSTED,
    /** The database store is still being prepared and is not yet ready for traffic. */
    STORE_PREPARING,
    // what a store method refuses
    /** A store-level data integrity check failed. */
    INTEGRITY_FAILED,
    /** An optimistic concurrency check failed due to a stale revision. */
    STALE_REVISION,
    // the database's configuration, credentials, encoding and clock
    /** The database connection configuration is invalid or incomplete. */
    INVALID_DATABASE_CONFIG,
    /** No JDBC driver could be loaded from the configured driver path. */
    DB_DRIVER_NOT_FOUND,
    /** None of the loaded JDBC drivers accepts the configured JDBC URL. */
    DB_DRIVER_REJECTS_URL,
    /** The JDBC URL or connected server names a database product not supported by this library. */
    UNSUPPORTED_DATABASE_PRODUCT,
    /** The configured database product is explicitly refused by the application. */
    DATABASE_PRODUCT_REFUSED,
    /** The configured JDBC URL product does not match the product reported by the connection or dialect. */
    DATABASE_PRODUCT_MISMATCH,
    /** A non-loopback or TLS-enabled database connection does not enforce full server certificate and hostname verification. */
    REMOTE_DB_TLS_NOT_VERIFIED,
    /** The database credential file could not be read, was empty, or was not valid UTF-8. */
    DB_CREDENTIAL_UNREADABLE,
    /** The database or schema character set cannot preserve UTF-8 text. */
    DB_ENCODING_MISMATCH,
    /** The database page size is smaller than the minimum required by the schema. */
    DB_PAGE_SIZE_TOO_SMALL,
    /** The database clock is not configured in UTC. */
    DB_TIME_ZONE_NOT_UTC,
    // the migrations
    /** A schema migration failed to apply or its history could not be read. */
    MIGRATION_FAILED,
    /** An already applied migration script no longer matches its recorded digest. */
    MIGRATION_CHANGED,
    /** A migration recorded in history is missing from the available scripts. */
    MIGRATION_MISSING,
    /** An unapplied migration script has a version lower than the highest applied version. */
    MIGRATION_OUT_OF_ORDER,
    /** The migration script version numbers are not contiguous starting at 1. */
    MIGRATION_GAP
}
