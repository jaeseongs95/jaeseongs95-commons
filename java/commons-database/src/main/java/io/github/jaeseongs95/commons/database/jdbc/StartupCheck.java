// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

/** What is asked of the database before a new pool is handed out ({@link DataSourceFactory.PoolOptions#checks()}). */
public enum StartupCheck {
    /** The server is the product the URL names and not older than this library or the application takes ({@link DataSourceFactory#requireProduct}). */
    PRODUCT,
    /** The database keeps UTF-8 text ({@link DataSourceFactory#verifyEncoding}). */
    ENCODING,
    /** The JVM and the database's clock are in UTC ({@link DatabaseClock}). */
    UTC
}
