// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import java.util.Objects;

import org.apache.catalina.Container;
import org.apache.catalina.Context;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;

/**
 * The HTTP sessions of the embedded Tomcat of a test server, read off its session managers. A request that makes a session raises the count even when the session is dropped at once, so a
 * count that stays the same shows that no session was made in between.
 */
public final class ServletSessions {
    private ServletSessions() {
    }

    /**
     * The number of HTTP sessions that the server of this context has made since it started.
     *
     * @param context an application context that runs an embedded Tomcat
     * @return the count over every web application of the server
     */
    public static long created(ApplicationContext context) {
        TomcatWebServer server = (TomcatWebServer) Objects.requireNonNull(((WebServerApplicationContext) context).getWebServer(), "the context runs no web server");
        long created = 0;
        for (Container child : server.getTomcat().getHost().findChildren()) {
            created += ((Context) child).getManager().getSessionCounter();
        }
        return created;
    }
}
