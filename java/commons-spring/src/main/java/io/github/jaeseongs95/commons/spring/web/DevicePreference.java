// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.Nullable;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

import io.github.jaeseongs95.commons.base.Tokens;

/**
 * The kind of device of a request: the one the person chose, which a cookie keeps, else the one that {@code User-Agent} and {@code Sec-CH-UA-Mobile} name. An answer that
 * depends on it varies by {@code User-Agent} and {@code Sec-CH-UA-Mobile}. Needs spring-web and the servlet API on the class path.
 */
public final class DevicePreference {
    private static final List<String> TABLET_TOKENS = List.of("ipad", "tablet");
    // Android and Amazon Silk name a tablet neither "tablet" nor, on a tablet, "Mobile"; Silk does not even when it asks for desktop sites.
    private static final List<String> TABLET_UNLESS_PHONE_TOKENS = List.of("android", "silk/");
    private static final List<String> PHONE_TOKENS = List.of("mobi", "iphone", "ipod", "opera mini");

    private final String cookieName;
    private final boolean secure;
    private final Duration maxAge;

    /**
     * A preference that a cookie keeps.
     *
     * @param cookieName the name of the cookie
     * @param secure whether the cookie is sent over HTTPS alone
     * @param maxAge how long a choice is remembered
     */
    public DevicePreference(String cookieName, boolean secure, Duration maxAge) {
        this.cookieName = Objects.requireNonNull(cookieName, "cookieName");
        this.secure = secure;
        this.maxAge = Objects.requireNonNull(maxAge, "maxAge");
    }

    /**
     * The kind of device of a request. An iPad that asks for desktop sites is seen as a desktop here; the page can correct it, as the browser tells it its touch points.
     *
     * @param request the request
     * @return the kind, and whether the person chose it
     */
    public Resolution resolve(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                Optional<DeviceClass> chosen = cookieName.equals(cookie.getName()) ? Tokens.find(cookie.getValue(), DeviceClass.values()) : Optional.empty();
                if (chosen.isPresent()) {
                    return new Resolution(chosen.get(), true);
                }
            }
        }
        return new Resolution(detected(request), false);
    }

    /**
     * Writes the choice of the person into the cookie, or removes the cookie so that the headers name the device again.
     *
     * @param response the response
     * @param chosen the kind, or {@code null} to forget the choice
     */
    public void write(HttpServletResponse response, @Nullable DeviceClass chosen) {
        ResponseCookie cookie = ResponseCookie.from(cookieName, chosen == null ? "" : chosen.token())
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .maxAge(chosen == null ? Duration.ZERO : maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static DeviceClass detected(HttpServletRequest request) {
        String userAgent = Objects.requireNonNullElse(request.getHeader(HttpHeaders.USER_AGENT), "").toLowerCase(Locale.ROOT);
        boolean phone = PHONE_TOKENS.stream().anyMatch(userAgent::contains);
        // a tablet is looked for first: Android and Silk name it only by leaving "Mobile" out, and its browser says "?0" like a desktop
        if (TABLET_TOKENS.stream().anyMatch(userAgent::contains) || !phone && TABLET_UNLESS_PHONE_TOKENS.stream().anyMatch(userAgent::contains)) {
            return DeviceClass.TABLET;
        }
        return phone || "?1".equals(request.getHeader("Sec-CH-UA-Mobile")) ? DeviceClass.PHONE : DeviceClass.DESKTOP;
    }

    /**
     * The kind of device of a request.
     *
     * @param device the kind
     * @param chosen whether the person chose it, rather than the headers naming it
     */
    public record Resolution(DeviceClass device, boolean chosen) {
    }
}
