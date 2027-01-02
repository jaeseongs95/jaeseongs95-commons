// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import java.io.IOException;
import java.security.InvalidKeyException;
import java.time.Duration;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;

import io.github.jaeseongs95.commons.crypto.Ed25519;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;
import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionConfiguration;
import io.github.jaeseongs95.commons.server.BodyGuardFilter;
import io.github.jaeseongs95.commons.server.SecurityHeaders;
import io.github.jaeseongs95.commons.spring.RequestLocale;
import io.github.jaeseongs95.commons.spring.database.EnableGuardedWrites;
import io.github.jaeseongs95.commons.spring.database.GuardedWrite;
import io.github.jaeseongs95.commons.spring.database.GuardedWriteProperties;
import io.github.jaeseongs95.commons.spring.message.CatalogMessageSource;
import tools.jackson.databind.json.JsonMapper;

@SpringBootApplication
@Import(DatabaseTransactionConfiguration.class)
@EnableGuardedWrites
@EnableConfigurationProperties(Application.E2eGuardedProps.class)
@RestController
public class Application {
    @ConfigurationProperties(prefix = "e2e.guarded")
    record E2eGuardedProps(int permits, Duration maxWait, String transactionManagerBeanName) {
    }

    private final MessageSource messages;
    private final JdbcClient databaseJdbcClient;
    private final ColumnTypeOverrides columnTypeOverrides;
    private final GuardedWriteProperties guardedWriteProperties;

    public Application(
            MessageSource messages,
            @Qualifier("databaseJdbcClient") JdbcClient databaseJdbcClient,
            ColumnTypeOverrides columnTypeOverrides,
            GuardedWriteProperties guardedWriteProperties) {
        this.messages = messages;
        this.databaseJdbcClient = databaseJdbcClient;
        this.columnTypeOverrides = columnTypeOverrides;
        this.guardedWriteProperties = guardedWriteProperties;
    }

    @Bean
    static GuardedWriteProperties guardedWriteProperties(E2eGuardedProps props) {
        return new GuardedWriteProperties(props.permits(), props.maxWait(), props.transactionManagerBeanName());
    }

    @GetMapping("/guarded-check")
    @GuardedWrite
    public String guardedCheck() {
        return guardedWriteProperties.permits() + "|" + guardedWriteProperties.transactionManagerBeanName();
    }

    @GetMapping("/tx-check")
    public String txCheck() {
        Integer one = databaseJdbcClient.sql("SELECT 1").query(Integer.class).single();
        var oracleTypes = columnTypeOverrides.applyTo(DatabaseProduct.ORACLE).columnTypes();
        String varchar = oracleTypes.varcharType(20);
        String decimal = oracleTypes.decimalType(10, 2);
        String date = oracleTypes.dateType();
        String varbinary = oracleTypes.varbinaryType(16);
        boolean invalidRejected = false;
        try {
            Ed25519.publicKey("not-a-key");
        } catch (InvalidKeyException refused) {
            invalidRejected = true;
        }
        return one + "|" + varchar + "|" + decimal + "|" + date + "|" + varbinary + "|" + invalidRejected;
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
