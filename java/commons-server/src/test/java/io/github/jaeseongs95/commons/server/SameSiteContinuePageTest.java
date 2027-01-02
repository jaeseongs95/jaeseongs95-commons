// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class SameSiteContinuePageTest {
    // TODO-CASE The page that moves the browser on names the target in its refresh and its link, escapes every text and carries the given cache header.
    @Test
    void thePageMovesOnToTheTarget() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        SameSiteContinuePage.write(response, Locale.KOREA, "/list?a=1&b=\"<x>\"", "<계속>", "이동 & 열기", "no-store");

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).startsWith("text/html").containsIgnoringCase("charset=UTF-8");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        String href = "/list?a=1&amp;b=&quot;&lt;x&gt;&quot;";
        assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                .startsWith("<!DOCTYPE html><html lang=\"ko-KR\">")
                .contains("<meta http-equiv=\"refresh\" content=\"0;url=" + href + "\">")
                .contains("<title>&lt;계속&gt;</title>", "<h1>&lt;계속&gt;</h1>")
                .contains("<a href=\"" + href + "\">이동 &amp; 열기</a>")
                .doesNotContain("<x>", "<계속>");
    }

    // TODO-CASE An address that leads out of the application is refused before anything is written.
    @ParameterizedTest
    @ValueSource(strings = {"https://other.example/", "//other.example", "/\\other.example", "page", "/a\nb", ""})
    void anAddressOfElsewhereIsRefused(String target) {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> SameSiteContinuePage.write(response, Locale.ENGLISH, target, "t", "l", "no-store")).isInstanceOf(IllegalArgumentException.class);

        assertThat(response.getContentAsByteArray()).isEmpty();
        assertThat(response.getHeader("Cache-Control")).isNull();
    }

    // TODO-CASE A long path of the application is followed; its length is for the caller to bound.
    @Test
    void aLongTargetIsWritten() throws Exception {
        String target = "/" + "a".repeat(2_000);
        MockHttpServletResponse response = new MockHttpServletResponse();

        SameSiteContinuePage.write(response, Locale.ENGLISH, target, "t", "l", "no-store");

        assertThat(response.getContentAsString()).contains("url=" + target + "\"");
    }
}
