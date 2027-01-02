// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.csrf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.veridger.adapter.junit5.VeridgerKind;

/** Run with the CSRF filter of Spring Security itself, so what a chain does is what is tested. */
@VeridgerKind("SEC")
class StatelessCsrfTest {
    private static final String ALLOWED = "http://localhost:3000";
    private static final String HEADER = "X-Upload-Ticket";
    private static final Set<String> VALID = Set.of("ticket-1", "ticket-2");

    private record Outcome(int status, boolean passed) {
    }

    private static final Outcome PASSED = new Outcome(200, true);
    private static final Outcome REFUSED = new Outcome(403, false);

    private static Outcome run(StatelessCsrf.Csrf csrf, MockHttpServletRequest request) throws IOException, ServletException {
        CsrfFilter filter = new CsrfFilter(csrf.repository());
        filter.setRequestHandler(csrf.handler());
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(request.getSession(false)).as("no session is made").isNull();
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).as("no cookie is set").isNull();
        assertThat(response.getCookies()).isEmpty();
        return new Outcome(response.getStatus(), chain.getRequest() != null);
    }

    private static MockHttpServletRequest request(String method, String header, String... values) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/endpoint");
        for (String value : values) {
            request.addHeader(header, value);
        }
        return request;
    }

    // TODO-CASE A chain bound to origins passes a POST of an allowed or no origin, with or without a cookie, and refuses any other.
    @Test
    void theTokenIsBoundToTheOrigin() throws Exception {
        StatelessCsrf.Csrf csrf = StatelessCsrf.originBound(new AllowedOrigins(List.of(ALLOWED))::allows);

        assertThat(run(csrf, request("POST", HttpHeaders.ORIGIN))).isEqualTo(PASSED);
        assertThat(run(csrf, request("POST", HttpHeaders.ORIGIN, "HTTP://LOCALHOST:3000"))).isEqualTo(PASSED);
        MockHttpServletRequest withCookie = request("POST", HttpHeaders.ORIGIN);
        withCookie.setCookies(new Cookie("JSESSIONID", "0123456789ABCDEF"));
        assertThat(run(csrf, withCookie)).isEqualTo(PASSED);

        assertThat(run(csrf, request("POST", HttpHeaders.ORIGIN, "https://other.example"))).as("another origin").isEqualTo(REFUSED);
        assertThat(run(csrf, request("POST", HttpHeaders.ORIGIN, ALLOWED, ALLOWED))).as("two Origin headers").isEqualTo(REFUSED);
        assertThat(run(csrf, request("POST", HttpHeaders.ORIGIN, "null"))).as("an opaque origin").isEqualTo(REFUSED);
        assertThat(run(csrf, request("GET", HttpHeaders.ORIGIN, "https://other.example"))).as("a safe method is not a CSRF case").isEqualTo(PASSED);
    }

    // TODO-CASE The unstored repository keeps nothing and makes a new token with the usual header and parameter names each time.
    @Test
    void theUnstoredRepositoryKeepsNothing() {
        CsrfTokenRepository repository = StatelessCsrf.unstored();
        MockHttpServletRequest request = request("POST", HttpHeaders.ORIGIN);
        MockHttpServletResponse response = new MockHttpServletResponse();

        CsrfToken first = repository.generateToken(request);
        repository.saveToken(first, request, response);

        assertThat(first.getHeaderName()).isEqualTo("X-CSRF-TOKEN");
        assertThat(first.getParameterName()).isEqualTo("_csrf");
        assertThat(repository.generateToken(request).getToken()).isNotEqualTo(first.getToken());
        assertThat(repository.loadToken(request)).isNull();
        assertThat(request.getSession(false)).isNull();
        assertThat(response.getHeaderNames()).isEmpty();
    }

    // TODO-CASE Only a request with exactly one valid ticket in its header passes the filter.
    @Test
    void onlyAValidTicketPasses() throws Exception {
        StatelessCsrf.Csrf csrf = StatelessCsrf.headerTicket(HEADER, VALID::contains);

        assertThat(run(csrf, request("POST", HEADER, "ticket-1"))).isEqualTo(PASSED);
        assertThat(run(csrf, request("POST", HEADER, "ticket-2"))).isEqualTo(PASSED);
        assertThat(run(csrf, request("POST", HEADER))).as("no ticket").isEqualTo(REFUSED);
        assertThat(run(csrf, request("POST", HEADER, "forged"))).as("an invalid ticket").isEqualTo(REFUSED);
        assertThat(run(csrf, request("POST", HEADER, "ticket-1", "ticket-2"))).as("two ticket headers").isEqualTo(REFUSED);
        assertThat(run(csrf, request("POST", HEADER, "ticket-1", "forged"))).as("a valid and an invalid header").isEqualTo(REFUSED);
        assertThat(run(csrf, request("POST", HEADER, ""))).as("an empty ticket").isEqualTo(REFUSED);
        assertThat(run(csrf, request("PUT", HEADER))).as("another unsafe method with no ticket").isEqualTo(REFUSED);
        assertThat(run(csrf, request("DELETE", HEADER, "forged"))).as("another unsafe method, forged").isEqualTo(REFUSED);
    }

    // TODO-CASE The ticket is read from the header only, so no parameter is read and no body parsed to find it.
    @Test
    void theParameterIsNotATokenAndIsNotRead() throws Exception {
        StatelessCsrf.Csrf csrf = StatelessCsrf.headerTicket(HEADER, VALID::contains);
        MockHttpServletRequest parameterOnly = request("POST", HEADER);
        parameterOnly.setParameter("_csrf", "ticket-1");
        MockHttpServletRequest both = request("POST", HEADER, "forged");
        both.setParameter("_csrf", "ticket-1");
        MockHttpServletRequest counting = new MockHttpServletRequest("POST", "/endpoint") {
            @Override
            public String getParameter(String name) {
                throw new AssertionError("the parameter " + name + " must not be read: the body would be parsed");
            }
        };
        counting.addHeader(HEADER, "ticket-1");

        assertThat(run(csrf, parameterOnly)).isEqualTo(REFUSED);
        assertThat(run(csrf, both)).isEqualTo(REFUSED);
        assertThat(run(csrf, counting)).isEqualTo(PASSED);
    }

    // TODO-CASE The ticket repository expects the valid ticket of the request, saves nothing and never makes a valid token.
    @Test
    void theTicketRepositoryIsStateless() {
        CsrfTokenRepository repository = StatelessCsrf.headerTicket(HEADER, VALID::contains).repository();

        CsrfToken loaded = Objects.requireNonNull(repository.loadToken(request("POST", HEADER, "ticket-1")));
        assertThat(loaded.getToken()).isEqualTo("ticket-1");
        assertThat(loaded.getHeaderName()).isEqualTo(HEADER);
        assertThat(loaded.getParameterName()).isEqualTo("_csrf");
        assertThat(repository.loadToken(request("POST", HEADER))).isNull();
        assertThat(repository.loadToken(request("POST", HEADER, "forged"))).isNull();
        assertThat(repository.loadToken(request("POST", HEADER, "ticket-1", "ticket-2"))).isNull();
        MockHttpServletResponse response = new MockHttpServletResponse();
        repository.saveToken(loaded, request("POST", HEADER, "ticket-1"), response);
        assertThat(response.getHeaderNames()).isEmpty();
        assertThat(response.getCookies()).isEmpty();
        CsrfToken first = repository.generateToken(request("POST", HEADER));
        assertThat(first.getToken()).isNotEqualTo(repository.generateToken(request("POST", HEADER)).getToken()).isNotIn(VALID);
        assertThat(first.getHeaderName()).isEqualTo(HEADER);
        assertThatThrownBy(() -> StatelessCsrf.headerTicket(" ", VALID::contains)).isInstanceOf(IllegalArgumentException.class);
    }
}
