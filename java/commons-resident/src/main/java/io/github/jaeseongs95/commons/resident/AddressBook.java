// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.util.Optional;

/**
 * Where the address of the program of one state folder is kept. Its format is the product's.
 *
 * @param <A> the address
 */
public interface AddressBook<A extends ProgramAddress> {

    /**
     * The address that is published.
     *
     * @return the address, or empty when there is none or what is there is no address
     * @throws IOException when it cannot be read
     */
    Optional<A> read() throws IOException;

    /**
     * Takes the address away, whatever it holds.
     *
     * @throws IOException when it cannot be removed
     */
    void remove() throws IOException;
}
