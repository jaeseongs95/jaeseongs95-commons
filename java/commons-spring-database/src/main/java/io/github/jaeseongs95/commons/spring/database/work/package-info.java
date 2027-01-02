// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * Procedures that an application runs over stores of its own: a call that is made at most once under its key ({@code IdempotentCalls}), calls carried out apart from the request that
 * asks for them ({@code BackgroundCalls}) and the removal of files that are due ({@code DueFiles}). No SQL is here: each procedure reaches its state through an interface, which the
 * application implements (the receipts also by {@code store.ReceiptRows}). No procedure opens a transaction; the application decides where its transactions begin and end.
 */
@NullMarked
package io.github.jaeseongs95.commons.spring.database.work;

import org.jspecify.annotations.NullMarked;
