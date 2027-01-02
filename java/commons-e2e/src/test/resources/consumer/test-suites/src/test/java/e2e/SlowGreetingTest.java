// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class SlowGreetingTest {
    @Test
    @Tag("slow")
    void greets() {
        assertEquals("hello e2e", Greeting.of("e2e"));
    }
}
