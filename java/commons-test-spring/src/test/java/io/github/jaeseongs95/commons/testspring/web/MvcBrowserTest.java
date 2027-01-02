// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.veridger.adapter.junit5.VeridgerKind;

/** Each browser on MockMvc has its own session and address and sends the token of the page. */
@VeridgerKind("UNIT")
class MvcBrowserTest {
    private static final LoginPaths PATHS = LoginPaths.springDefaults("/probe");

    private static MvcBrowser browser(MockMvc mvc) {
        return new MvcBrowser(mvc, PATHS, Documents.FIELDS);
    }

    private static String who(MvcBrowser browser) throws Exception {
        return browser.perform(browser.get("/who")).andReturn().getResponse().getContentAsString();
    }

    // TODO-CASE Two browsers have their own session and client address, and only the one that was signed in is.
    @Test
    void browsersAreApart() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SignInSite(false)).build();
        MvcBrowser one = browser(mvc).signedIn(UsernamePasswordAuthenticationToken.authenticated("alice", null, List.of()));
        MvcBrowser two = browser(mvc);

        assertEquals(one.address() + " alice", who(one));
        assertEquals(two.address() + " nobody", who(two));
        assertNotEquals(one.address(), two.address());
        assertNotEquals(one.session().getId(), two.session().getId());
    }

    // TODO-CASE Every number of a browser gives its own well-formed private address.
    @Test
    void addressesStayWellFormed() {
        assertEquals("10.0.0.1", MvcBrowser.addressOf(1));
        assertEquals("10.0.1.0", MvcBrowser.addressOf(256));
        assertEquals("10.0.253.232", MvcBrowser.addressOf(65_000));
        assertEquals("10.255.255.255", MvcBrowser.addressOf(0xFF_FFFF));
    }

    // TODO-CASE A one-time token is posted with the CSRF token that the login page gave.
    @Test
    void theCodeIsSentWithTheTokenOfThePage() throws Exception {
        MvcBrowser browser = browser(MockMvcBuilders.standaloneSetup(new SignInSite(false)).build());

        assertEquals("page", browser.page("/login").component());
        assertEquals("token-1", browser.csrfOf("/login"));
        assertEquals(302, browser.signInWithCode("good").andReturn().getResponse().getStatus());
        assertEquals(403, browser.signInWithCode("bad").andReturn().getResponse().getStatus());
    }

    // TODO-CASE The check that a passkey does not sign in passes where it is refused and fails where it signs in.
    @Test
    void aRefusedPasskeySignInIsAsserted() throws Exception {
        browser(MockMvcBuilders.standaloneSetup(new SignInSite(false)).build()).assertPasskeySignInRefused();
        MvcBrowser accepted = browser(MockMvcBuilders.standaloneSetup(new SignInSite(true)).build());

        assertThrows(AssertionError.class, accepted::assertPasskeySignInRefused);
    }

    // TODO-CASE Form fields are made from names and values, a repeated name keeping each value, and a name without a value is refused.
    @Test
    void fieldsAreMadeFromPairs() {
        assertEquals(List.of("1", "2"), MvcBrowser.fields("a", "1", "a", "2").get("a"));
        assertThrows(IllegalArgumentException.class, () -> MvcBrowser.fields("a"));
    }
}
