// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import org.checkerframework.checker.tainting.qual.Untainted;

/**
 * Receives fixed SQL text fragments emitted by dialect and DDL formatting methods so callers can
 * interleave SQL literals and bound parameters in exact target emission order.
 */
@FunctionalInterface
public interface SqlFragmentSink {
    /**
     * Appends a fixed SQL fragment to this sink.
     *
     * @param sql the fixed SQL text fragment
     * @return this sink for fluent chaining
     */
    SqlFragmentSink text(@Untainted String sql);
}
