// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.modelfixture;

import java.time.LocalDate;

/** Fields that hold a time in another way. */
public record WrongTimes(LocalDate day, String createdAt) {
}
