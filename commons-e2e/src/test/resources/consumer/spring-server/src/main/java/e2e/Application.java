// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import java.io.IOException;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;

import io.github.jaeseongs95.commons.server.BodyGuardFilter;
import io.github.jaeseongs95.commons.server.SecurityHeaders;
import io.github.jaeseongs95.commons.spring.RequestLocale;
import io.github.jaeseongs95.commons.spring.message.CatalogMessageSource;
import tools.jackson.databind.json.JsonMapper;

@SpringBootApplication
@RestController
public class Application {
    private final MessageSource messages;

    public Application(MessageSource messages) {
        this.messages = messages;
    }

    @GetMapping("/greeting")
    public String greeting() {
        return messages.getMessage("greeting", new Object[] {"e2e"}, RequestLocale.current());
    }

    @PostMapping("/echo")
    public String echo(@RequestBody String body) {
        return body;
    }

    /** Static, so that the message source exists before the application object that takes it. */
    @Bean
    static MessageSource messageSource() {
        return new CatalogMessageSource(new PathMatchingResourcePatternResolver(), JsonMapper.builder().build(), "classpath*:locales", _ -> false);
    }

    @Bean
    static FilterRegistrationBean<OncePerRequestFilter> securityHeaders() {
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
                response.setHeader(SecurityHeaders.CONTENT_SECURITY_POLICY, "default-src 'none'");
                response.setHeader(SecurityHeaders.REFERRER_POLICY, "no-referrer");
                chain.doFilter(request, response);
            }
        });
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    static FilterRegistrationBean<BodyGuardFilter> bodyGuard() {
        FilterRegistrationBean<BodyGuardFilter> registration = new FilterRegistrationBean<>(new BodyGuardFilter(32, Set.of(), (_, response, status, reason) -> {
            response.setStatus(status.value());
            response.setHeader("X-Refusal", reason.name());
        }));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }
}
