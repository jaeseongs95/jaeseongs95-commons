// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package example.consumer;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/** A row of the application without a version. */
@Table("MEMO")
record Memo(@Id String id, String note) {
}
