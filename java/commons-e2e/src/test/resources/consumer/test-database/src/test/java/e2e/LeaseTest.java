// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

@DatabaseTest
class LeaseTest {
    @Test
    void takesALease(DatabaseLease lease) {
        System.out.println("e2e.lease=" + lease.product());
    }
}
