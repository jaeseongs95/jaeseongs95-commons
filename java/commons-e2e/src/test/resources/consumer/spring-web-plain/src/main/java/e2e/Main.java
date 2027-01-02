// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.util.Map;
import java.util.Set;

import io.github.jaeseongs95.commons.spring.web.ListAddress;
import io.github.jaeseongs95.commons.spring.web.QueryAddress;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        String address = QueryAddress.of("/items", Map.of("q", "a b"));
        System.out.println("e2e.address=" + address);
        System.out.println("e2e.read=" + ListAddress.parse(address, "/items", Set.of("q"), 100).orElseThrow().first("q"));
        System.out.println("e2e.webmvc=" + present("org.springframework.web.servlet.DispatcherServlet"));
        System.out.println("e2e.servlet=" + present("jakarta.servlet.Servlet"));
    }

    private static boolean present(String type) {
        try {
            Class.forName(type, false, Main.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException absent) {
            return false;
        }
    }
}
