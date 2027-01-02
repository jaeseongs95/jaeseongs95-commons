// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;

/** An address book in memory that a test can watch. */
class MemoryBook implements AddressBook<TestAddress> {

    final AtomicReference<@Nullable TestAddress> address = new AtomicReference<>();

    @Override
    public Optional<TestAddress> read() throws IOException {
        return Optional.ofNullable(address.get());
    }

    @Override
    public void remove() throws IOException {
        address.set(null);
    }
}
