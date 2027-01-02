// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import io.github.jaeseongs95.commons.testspring.BindFailureText;
import io.github.jaeseongs95.commons.testspring.web.LoginPaths;

/** Uses the tools that need no web stack. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        System.out.println("e2e.paths=" + LoginPaths.springDefaults("/me").page());
        System.out.println("e2e.failure=" + BindFailureText.of(new IllegalStateException("outer", new IllegalArgumentException("inner"))).contains("inner"));
        System.out.println("e2e.webmvc=" + present("org.springframework.web.servlet.DispatcherServlet"));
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
