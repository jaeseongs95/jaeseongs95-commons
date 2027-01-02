// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package example.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.jdbc.autoconfigure.DataJdbcRepositoriesAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampConversions;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * An application whose repositories are in a package of its own, away from the library's: Spring Data looks for the implementation of {@code AggregateInserts} in the base packages
 * of the application only, so it finds it through {@code META-INF/spring.factories} or the repository cannot be made.
 */
@VeridgerKind("INT")
class AggregateInsertsRepositoryTest {
    @AutoConfigurationPackage
    @Configuration(proxyBeanMethods = false)
    static class Application {
        @Bean
        Timestamps timestamps() {
            return new Timestamps(ChronoUnit.MICROS);
        }
    }

    // TODO-CASE a repository outside the library's package inserts new rows through the fragment, returns them as stored and keeps their microseconds
    @Test
    void aRepositoryOfAnotherPackageInsertsThroughTheFragment() {
        new ApplicationContextRunner()
                .withUserConfiguration(Application.class)
                .withPropertyValues("spring.datasource.generate-unique-name=true")
                .withConfiguration(AutoConfigurations.of(
                        DataSourceAutoConfiguration.class,
                        JdbcTemplateAutoConfiguration.class,
                        DataSourceTransactionManagerAutoConfiguration.class,
                        DataJdbcRepositoriesAutoConfiguration.class,
                        UtcTimestampConversions.class))
                .run(context -> {
                    context.getBean(JdbcTemplate.class).execute("CREATE TABLE RECEIPT (ID VARCHAR(16) PRIMARY KEY, RECEIVED_AT TIMESTAMP(6) NOT NULL, VERSION BIGINT NOT NULL)");
                    Receipts receipts = context.getBean(Receipts.class);
                    Instant received = Instant.parse("2026-11-05T10:00:00.123456Z");

                    Receipt first = receipts.insert(new Receipt("first", received, null));
                    assertEquals(0L, first.version(), "the version the insert filled in is in the returned aggregate");
                    receipts.insertAll(List.of(new Receipt("second", received, null), new Receipt("third", received, null)));

                    assertEquals(first, receipts.findById("first").orElseThrow());
                    assertEquals(received, receipts.findById("third").orElseThrow().receivedAt());
                    assertEquals(3, receipts.count());
                    assertThrows(DuplicateKeyException.class, () -> receipts.insert(new Receipt("first", received, null)));
                    assertEquals(3, receipts.count());
                });
    }
}
