// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class BrowserNavigationTest {

    private static boolean navigates(String accept) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept", accept);
        return BrowserNavigation.navigates(request);
    }

    // TODO-CASE A browser navigates when it names text/html with a quality above zero, and neither a wildcard, a refusal of HTML, a broken header nor no header counts.
    @Test
    void onlyNamedHtmlWithAQualityIsANavigation() {
        assertThat(navigates("text/html,application/xhtml+xml,*/*;q=0.8")).isTrue();
        assertThat(navigates("application/json, text/html;q=0.1")).isTrue();
        assertThat(navigates("*/*")).isFalse();
        assertThat(navigates("text/*")).isFalse();
        assertThat(navigates("text/html;q=0, */*")).isFalse();
        assertThat(navigates("application/json")).isFalse();
        assertThat(navigates("text/html, not a type")).isFalse();
        assertThat(BrowserNavigation.navigates(new MockHttpServletRequest())).isFalse();
    }
}
