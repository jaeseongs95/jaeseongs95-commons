// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.jdbc.autoconfigure.DataJdbcRepositoriesAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.jdbc.core.convert.JdbcCustomConversions;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.PlatformTransactionManager;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;
import io.github.jaeseongs95.commons.database.content.ContentText;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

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
        Timestamps timestamps() {
            return new Timestamps(ChronoUnit.MICROS);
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
                    assertTrue(conversions.hasCustomReadTarget(LocalDateTime.class, Instant.class));
                    assertTrue(conversions.hasCustomWriteTarget(ContentText.class, String.class));
                    assertTrue(conversions.hasCustomReadTarget(String.class, ContentText.class));
                });
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0030")
    void autoConfiguresWithBootDataSourceAndWithoutContentColumnCodec() {
        new ApplicationContextRunner()
                .withUserConfiguration(AutoConfigPackageOnly.class)
                .withPropertyValues("spring.datasource.generate-unique-name=true")
                .withConfiguration(AutoConfigurations.of(
                        DataSourceAutoConfiguration.class,
                        JdbcTemplateAutoConfiguration.class,
                        DataSourceTransactionManagerAutoConfiguration.class,
                        DataJdbcRepositoriesAutoConfiguration.class,
                        UtcTimestampConversions.class))
                .run(context -> {
                    assertTrue(context.containsBean("utcTimestampConversions"));
                    JdbcCustomConversions conversions = context.getBean(JdbcCustomConversions.class);
                    assertTrue(conversions.hasCustomWriteTarget(Instant.class, LocalDateTime.class));
                    assertTrue(conversions.hasCustomReadTarget(Timestamp.class, Instant.class));
                    assertTrue(conversions.hasCustomReadTarget(LocalDateTime.class, Instant.class));
                    assertFalse(conversions.hasCustomWriteTarget(ContentText.class, String.class));
                    assertFalse(conversions.hasCustomReadTarget(String.class, ContentText.class));
                });
    }

    @Test
    void registersOnlyTimestampConvertersWhenContentColumnCodecBeanIsAbsent() {
        new ApplicationContextRunner()
                .withUserConfiguration(JdbcContextWithoutCodec.class)
                .withConfiguration(AutoConfigurations.of(DataJdbcRepositoriesAutoConfiguration.class, UtcTimestampConversions.class))
                .run(context -> {
                    assertTrue(context.containsBean("utcTimestampConversions"));
                    JdbcCustomConversions conversions = context.getBean(JdbcCustomConversions.class);
                    assertTrue(conversions.hasCustomWriteTarget(Instant.class, LocalDateTime.class));
                    assertTrue(conversions.hasCustomReadTarget(Timestamp.class, Instant.class));
                    assertTrue(conversions.hasCustomReadTarget(LocalDateTime.class, Instant.class));
                    assertFalse(conversions.hasCustomWriteTarget(ContentText.class, String.class));
                    assertFalse(conversions.hasCustomReadTarget(String.class, ContentText.class));
                });
    }

    @AutoConfigurationPackage
    @Configuration(proxyBeanMethods = false)
    static class AutoConfigPackageOnly {
        @Bean
        Timestamps timestamps() {
            return new Timestamps(ChronoUnit.MILLIS);
        }
    }

    @AutoConfigurationPackage
    @Configuration(proxyBeanMethods = false)
    static class JdbcContextWithoutCodec {
        @Bean
        Timestamps timestamps() {
            return new Timestamps(ChronoUnit.MILLIS);
        }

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
    }

    // TODO-CASE the conversions of the entities are not made where the application states no precision of its columns
    @Test
    void aContextThatStatesNoPrecisionDoesNotStart() {
        new ApplicationContextRunner()
                .withUserConfiguration(AutoConfigurationPackageAlone.class)
                .withPropertyValues("spring.datasource.generate-unique-name=true")
                .withConfiguration(AutoConfigurations.of(
                        DataSourceAutoConfiguration.class,
                        JdbcTemplateAutoConfiguration.class,
                        DataSourceTransactionManagerAutoConfiguration.class,
                        DataJdbcRepositoriesAutoConfiguration.class,
                        UtcTimestampConversions.class))
                .run(context -> {
                    Throwable failure = context.getStartupFailure();
                    assertNotNull(failure, "the context started");
                    assertInstanceOf(NoSuchBeanDefinitionException.class, NestedExceptionUtils.getMostSpecificCause(failure));
                });
    }

    @AutoConfigurationPackage
    @Configuration(proxyBeanMethods = false)
    static class AutoConfigurationPackageAlone {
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
