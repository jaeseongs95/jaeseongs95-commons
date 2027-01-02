// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package example.consumer;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Table;

/** A row of the application: written once under a key the application chose. */
@Table("RECEIPT")
record Receipt(@Id @NotBlank String id, Instant receivedAt, @Version @Nullable Long version) {
}
