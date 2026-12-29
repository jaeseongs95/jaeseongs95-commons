// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

/** Whose records a request may read. */
public enum ViewScope {
    /** The records of the principal's own person. */
    SELF,
    /** The records of the whole organization. */
    ORGANIZATION
}
