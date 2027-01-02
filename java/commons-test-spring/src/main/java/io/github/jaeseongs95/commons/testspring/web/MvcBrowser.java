// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/**
 * One browser on {@code MockMvc}: a session of its own and a client address of its own. It reads the CSRF token the way a browser does, from the data of the page, and sends it with its forms
 * and its JSON.
 */
public final class MvcBrowser {

    private static final AtomicInteger ADDRESSES = new AtomicInteger();

    private final MockMvc mvc;
    private final LoginPaths paths;
    private final DataPage.Fields fields;
    private final String address = addressOf(ADDRESSES.incrementAndGet());
    private final MockHttpSession session = new MockHttpSession();

    /**
     * A new browser with no session content.
     *
     * @param mvc the application
     * @param paths where its sign-ins are
     * @param fields the names of its pages
     */
    public MvcBrowser(MockMvc mvc, LoginPaths paths, DataPage.Fields fields) {
        this.mvc = Objects.requireNonNull(mvc, "mvc");
        this.paths = Objects.requireNonNull(paths, "paths");
        this.fields = Objects.requireNonNull(fields, "fields");
    }

    /** The private address of the browser of a number: each of the 2^24 numbers has its own. */
    static String addressOf(int number) {
        return "10." + (number >>> 16 & 255) + "." + (number >>> 8 & 255) + "." + (number & 255);
    }

    /**
     * Puts an authentication into the session, as a sign-in leaves it; for tests of what comes after a sign-in.
     *
     * @param authentication who is signed in
     * @return this browser
     */
    public MvcBrowser signedIn(Authentication authentication) {
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authentication));
        return this;
    }

    /**
     * The client address of the requests of this browser.
     *
     * @return the address
     */
    public String address() {
        return address;
    }

    /**
     * The session of this browser.
     *
     * @return the session
     */
    public MockHttpSession session() {
        return session;
    }

    /**
     * Where the sign-ins are.
     *
     * @return the paths
     */
    public LoginPaths paths() {
        return paths;
    }

    /**
     * A GET of a page.
     *
     * @param uri URI template
     * @param variables values of the template
     * @return the request
     */
    public MockHttpServletRequestBuilder get(String uri, Object... variables) {
        return withClient(MockMvcRequestBuilders.get(uri, variables).accept(MediaType.TEXT_HTML));
    }

    /**
     * A form post.
     *
     * @param uri address
     * @param values fields of the form
     * @param csrf the CSRF token, or {@code null} to send none
     * @return the request
     */
    public MockHttpServletRequestBuilder form(String uri, MultiValueMap<String, String> values, @Nullable String csrf) {
        MockHttpServletRequestBuilder request = withClient(MockMvcRequestBuilders.post(uri).accept(MediaType.TEXT_HTML))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).params(values);
        return csrf == null ? request : request.param("_csrf", csrf);
    }

    /**
     * A JSON post as a script of a page sends it, with the CSRF token in the header.
     *
     * @param path address, sent as it is written: its percent signs are not encoded again
     * @param csrf the CSRF token
     * @param body the JSON, or {@code null} for no body
     * @return the request
     */
    public MockHttpServletRequestBuilder json(String path, String csrf, @Nullable String body) {
        MockHttpServletRequestBuilder request = withClient(MockMvcRequestBuilders.post(URI.create(path)))
                .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON).header("X-CSRF-TOKEN", csrf);
        return body == null ? request : request.content(body);
    }

    /**
     * Sends a request.
     *
     * @param request the request
     * @return the answer
     * @throws Exception if the application throws
     */
    public ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request);
    }

    /**
     * The page at an address, which must answer 200.
     *
     * @param uri URI template
     * @param variables values of the template
     * @return what the server tells the browser to show
     * @throws Exception if the application throws
     */
    public DataPage page(String uri, Object... variables) throws Exception {
        return DataPage.of(perform(get(uri, variables)).andExpect(status().isOk()), fields);
    }

    /**
     * The CSRF token of a page, whatever its status: what a browser would send back.
     *
     * @param pageUri address of the page
     * @return the token
     * @throws Exception if the application throws
     */
    public String csrfOf(String pageUri) throws Exception {
        return DataPage.of(perform(get(pageUri)), fields).csrf();
    }

    /**
     * Asserts that a passkey does not sign this browser in: the options of a passkey sign-in and the sign-in itself are refused, and the browser is not signed in after them.
     *
     * @throws Exception if the application throws
     */
    public void assertPasskeySignInRefused() throws Exception {
        String csrf = csrfOf(paths.page());
        perform(json(paths.passkeyOptions(), csrf, null)).andExpect(status().is4xxClientError());
        perform(json(paths.passkeySignIn(), csrf, "{}")).andExpect(status().is4xxClientError());
        perform(get(paths.signedInProbe()).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }

    /**
     * The sign-in with a one-time token: the login page first, then the form.
     *
     * @param code the token
     * @return the answer to the form
     * @throws Exception if the application throws
     */
    public ResultActions signInWithCode(String code) throws Exception {
        String csrf = csrfOf(paths.page());
        return perform(form(paths.oneTimeToken(), fields("token", code), csrf));
    }

    /**
     * Form fields from alternating names and values; a name may repeat (check boxes).
     *
     * @param namesAndValues a name, its value, the next name and so on
     * @return the fields
     */
    public static MultiValueMap<String, String> fields(String... namesAndValues) {
        if (namesAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("a field name has no value");
        }
        MultiValueMap<String, String> values = new LinkedMultiValueMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            values.add(namesAndValues[i], namesAndValues[i + 1]);
        }
        return values;
    }

    private MockHttpServletRequestBuilder withClient(MockHttpServletRequestBuilder request) {
        return request.session(session).with(sent -> {
            sent.setRemoteAddr(address);
            return sent;
        });
    }
}
