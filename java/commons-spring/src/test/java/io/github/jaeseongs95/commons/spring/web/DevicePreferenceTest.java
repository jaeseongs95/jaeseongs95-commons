// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import jakarta.servlet.http.Cookie;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class DevicePreferenceTest {

    private final DevicePreference preference = new DevicePreference("VIEW", true, Duration.ofDays(30));

    private static MockHttpServletRequest request(String userAgent, @Nullable String mobileHint) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("User-Agent", userAgent);
        if (mobileHint != null) {
            request.addHeader("Sec-CH-UA-Mobile", mobileHint);
        }
        return request;
    }

    private DevicePreference.Resolution detected(DeviceClass device) {
        return new DevicePreference.Resolution(device, false);
    }

    // TODO-CASE The device is the one the person chose, else the tablet or phone that the headers name, else a desktop.
    @Test
    void theChoiceThenTheHeaders() {
        assertThat(preference.resolve(new MockHttpServletRequest())).isEqualTo(detected(DeviceClass.DESKTOP));
        assertThat(preference.resolve(request("Mozilla/5.0 Chrome/131.0.0.0 Safari/537.36", null))).isEqualTo(detected(DeviceClass.DESKTOP));
        assertThat(preference.resolve(request("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0) Mobile/15E148", null))).isEqualTo(detected(DeviceClass.PHONE));
        assertThat(preference.resolve(request("Mozilla/5.0 DesktopBrowser", "?1"))).isEqualTo(detected(DeviceClass.PHONE));
        assertThat(preference.resolve(request("Mozilla/5.0 Mobile", "?0"))).isEqualTo(detected(DeviceClass.PHONE));
        assertThat(preference.resolve(request("Mozilla/5.0 (iPad; CPU OS 18_0) Mobile/15E148", null))).isEqualTo(detected(DeviceClass.TABLET));
        assertThat(preference.resolve(request("Mozilla/5.0 (Linux; Android 15; SM-X810) Chrome/131.0.0.0 Safari/537.36", "?0")))
                .isEqualTo(detected(DeviceClass.TABLET));

        MockHttpServletRequest desktop = request("Mozilla/5.0 Mobile", "?1");
        desktop.setCookies(new Cookie("OTHER", "1"), new Cookie("VIEW", "desktop"));
        assertThat(preference.resolve(desktop)).isEqualTo(new DevicePreference.Resolution(DeviceClass.DESKTOP, true));

        MockHttpServletRequest phone = request("Mozilla/5.0 Chrome/131.0.0.0", "?0");
        phone.setCookies(new Cookie("VIEW", "phone"));
        assertThat(preference.resolve(phone)).isEqualTo(new DevicePreference.Resolution(DeviceClass.PHONE, true));

        MockHttpServletRequest unknown = request("Mozilla/5.0 DesktopBrowser", "?1");
        unknown.setCookies(new Cookie("VIEW", "watch"));
        assertThat(preference.resolve(unknown)).isEqualTo(detected(DeviceClass.PHONE));
    }

    // TODO-CASE A Silk tablet is a tablet, also when it asks for desktop sites, and a phone with Silk stays a phone.
    @Test
    void aSilkTabletIsATablet() {
        assertThat(preference.resolve(request("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Silk/120.4.1 like Chrome/120.0.0.0 Safari/537.36", "?0")).device()).isEqualTo(DeviceClass.TABLET);
        assertThat(preference.resolve(request("Mozilla/5.0 (Linux; Android 4.4.4; SD4930UR) AppleWebKit/537.36 (KHTML, like "
                + "Gecko) Silk/3.67 like Chrome/39.0.2171.93 Mobile Safari/537.36", null)).device()).isEqualTo(DeviceClass.PHONE);
    }

    // TODO-CASE The choice is kept in a hardened cookie, and forgetting it removes the cookie.
    @Test
    void theChoiceIsWrittenAndForgotten() {
        MockHttpServletResponse chosen = new MockHttpServletResponse();
        preference.write(chosen, DeviceClass.PHONE);
        MockHttpServletResponse forgotten = new MockHttpServletResponse();
        new DevicePreference("VIEW", false, Duration.ofDays(30)).write(forgotten, null);

        assertThat(chosen.getHeader("Set-Cookie")).contains("VIEW=phone", "Max-Age=2592000", "Secure", "HttpOnly", "SameSite=Lax", "Path=/");
        assertThat(forgotten.getHeader("Set-Cookie")).contains("VIEW=;", "Max-Age=0").doesNotContain("Secure");
    }
}
