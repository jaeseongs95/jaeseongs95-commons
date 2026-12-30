// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.jdbc.autoconfigure.DataJdbcRepositoriesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jdbc.core.convert.JdbcCustomConversions;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.PlatformTransactionManager;

import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;
import io.github.jaeseongs95.commons.database.content.ContentText;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

@VeridgerKind("UNIT")
class UtcTimestampConversionsTest {
    @AutoConfigurationPackage
    @Configuration(proxyBeanMethods = false)
    static class JdbcContext {
        @Bean
        EmbeddedDatabase dataSource() {
            return new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
        }

        @Bean
        NamedParameterJdbcOperations namedParameterJdbcOperations(DataSource dataSource) {
            return new NamedParameterJdbcTemplate(dataSource);
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        ContentColumnCodec contentColumnCodec() {
            return ContentColumnCodec.asWritten();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0022")
    void autoConfiguresBeforeDataJdbcRepositoriesAndRegistersEntityConverters() {
        new ApplicationContextRunner()
                .withUserConfiguration(JdbcContext.class)
                .withConfiguration(AutoConfigurations.of(DataJdbcRepositoriesAutoConfiguration.class, UtcTimestampConversions.class))
                .run(context -> {
                    assertTrue(context.containsBean("utcTimestampConversions"));
                    JdbcCustomConversions conversions = context.getBean(JdbcCustomConversions.class);
                    assertTrue(conversions.hasCustomWriteTarget(Instant.class, LocalDateTime.class));
                    assertTrue(conversions.hasCustomReadTarget(Timestamp.class, Instant.class));
                    assertTrue(conversions.hasCustomWriteTarget(ContentText.class, String.class));
                    assertTrue(conversions.hasCustomReadTarget(String.class, ContentText.class));
                });
    }

    @Test
    void backsOffWhenCustomJdbcCustomConversionsBeanIsPresent() {
        JdbcCustomConversions custom = new JdbcCustomConversions();
        new ApplicationContextRunner()
                .withUserConfiguration(JdbcContext.class)
                .withBean("customConversions", JdbcCustomConversions.class, () -> custom)
                .withConfiguration(AutoConfigurations.of(DataJdbcRepositoriesAutoConfiguration.class, UtcTimestampConversions.class))
                .run(context -> {
                    assertFalse(context.containsBean("utcTimestampConversions"));
                    assertSame(custom, context.getBean(JdbcCustomConversions.class));
                });
    }
}
