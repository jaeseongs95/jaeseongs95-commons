// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package example.consumer;

import org.springframework.data.repository.CrudRepository;

import io.github.jaeseongs95.commons.spring.database.AggregateInserts;
import io.github.jaeseongs95.commons.spring.database.AggregateUpdates;

/** A repository of the application; top-level, since Spring Data passes over nested ones. */
interface Receipts extends CrudRepository<Receipt, String>, AggregateInserts<Receipt>, AggregateUpdates<Receipt> {
}
