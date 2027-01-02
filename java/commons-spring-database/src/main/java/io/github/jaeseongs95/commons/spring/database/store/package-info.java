// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * The SQL of stores over tables of the application: the application names the tables and columns, this package brings no schema. Names are checked when a store is made and values are
 * always bound. A store joins the transaction of its caller and lets Spring's exceptions through.
 */
@NullMarked
package io.github.jaeseongs95.commons.spring.database.store;

import org.jspecify.annotations.NullMarked;
