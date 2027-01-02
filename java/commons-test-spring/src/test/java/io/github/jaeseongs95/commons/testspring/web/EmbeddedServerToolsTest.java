// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.Serial;
import java.net.URI;
import java.time.Duration;
import java.util.List;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.TestHttp;

/** The tools that look into an embedded server: they are registered by being beans, and they tell what the server did. */
@Timeout(120)
@VeridgerKind("INT")
class EmbeddedServerToolsTest {

    static final class SessionServlet extends HttpServlet {
        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
            switch (request.getRequestURI()) {
                case "/make" -> response.getWriter().write(request.getSession().getId());
                case "/change" -> response.getWriter().write(request.changeSessionId());
                default -> response.getWriter().write("no session");
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Server {
        @Bean
        TomcatServletWebServerFactory factory() {
            return new TomcatServletWebServerFactory(0);
        }

        @Bean
        ServletRegistrationBean<SessionServlet> servlet() {
            return new ServletRegistrationBean<>(new SessionServlet(), "/*");
        }

        @Bean
        CaughtSessions caughtSessions() {
            return new CaughtSessions();
        }

        @Bean
        RemoteAddressProbe probe() {
            return new RemoteAddressProbe("/session");
        }
    }

    // TODO-CASE As beans of an embedded server, the session keeper and the address probe see its sessions and requests, and the session count rises only when one is made.
    @Test
    void sessionsAndClientsOfTheServerAreSeen() throws Exception {
        try (AnnotationConfigServletWebServerApplicationContext context = new AnnotationConfigServletWebServerApplicationContext(Server.class);
                TestHttp http = new TestHttp(Duration.ofSeconds(30))) {
            String url = "http://127.0.0.1:" + Objects.requireNonNull(context.getWebServer(), "web server").getPort();
            CaughtSessions caught = context.getBean(CaughtSessions.class);
            RemoteAddressProbe probe = context.getBean(RemoteAddressProbe.class);
            long before = ServletSessions.created(context);

            http.send(TestHttp.Request.of("GET", URI.create(url + "/api/session")));

            assertEquals(before, ServletSessions.created(context));
            assertEquals(List.of("127.0.0.1"), probe.seen());
            assertEquals(List.of(false), probe.secure());

            String first = http.send(TestHttp.Request.of("GET", URI.create(url + "/make"))).text();

            assertEquals(before + 1, ServletSessions.created(context));
            assertEquals(first, caught.session(first).getId());
            assertEquals(1, probe.seen().size());

            String second = http.send(TestHttp.Request.of("GET", URI.create(url + "/change")).header("Cookie", "JSESSIONID=" + first)).text();

            assertEquals(second, caught.session(second).getId());
            assertThrows(NullPointerException.class, () -> caught.session(first));
            caught.session(second).invalidate();
            assertThrows(NullPointerException.class, () -> caught.session(second));
        }
    }
}
