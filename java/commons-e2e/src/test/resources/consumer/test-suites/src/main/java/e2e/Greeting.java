// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

public final class Greeting {
    private Greeting() {
    }

    public static String of(String name) {
        return "hello " + name;
    }
}
