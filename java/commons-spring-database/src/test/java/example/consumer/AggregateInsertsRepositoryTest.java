// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package example.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.Serial;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.data.jdbc.autoconfigure.DataJdbcRepositoriesAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.veridger.adapter.junit5.VeridgerCase;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampConversions;
import io.github.jaeseongs95.commons.spring.database.ValidatingBeforeConvert;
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

    /** The application with a table of its own in a database of its own. */
    private static ApplicationContextRunner application() {
        return new ApplicationContextRunner()
                .withUserConfiguration(Application.class)
                .withPropertyValues("spring.datasource.generate-unique-name=true")
                .withConfiguration(AutoConfigurations.of(
                        DataSourceAutoConfiguration.class,
                        JdbcTemplateAutoConfiguration.class,
                        DataSourceTransactionManagerAutoConfiguration.class,
                        DataJdbcRepositoriesAutoConfiguration.class,
                        UtcTimestampConversions.class));
    }

    private static Receipts receipts(ApplicationContext context) {
        context.getBean(JdbcTemplate.class).execute("CREATE TABLE RECEIPT (ID VARCHAR(16) PRIMARY KEY, RECEIVED_AT TIMESTAMP(6) NOT NULL, VERSION BIGINT NOT NULL)");
        return context.getBean(Receipts.class);
    }

    @Test
    @VeridgerCase("CF-TC-INT-0062")
    void aRepositoryOfAnotherPackageInsertsThroughTheFragment() {
        application()
                .run(context -> {
                    Receipts receipts = receipts(context);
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

    // TODO-CASE an update through the fragment writes over the stored version and refuses a stale one
    @Test
    void aRepositoryOfAnotherPackageUpdatesThroughTheFragment() {
        application().run(context -> {
            Receipts receipts = receipts(context);
            Instant received = Instant.parse("2026-11-05T10:00:00.123456Z");
            Receipt first = receipts.insert(new Receipt("first", received, null));

            Receipt changed = receipts.update(new Receipt("first", received.plusSeconds(1), first.version()));

            assertEquals(1L, changed.version());
            assertEquals(changed, receipts.findById("first").orElseThrow());
            assertThrows(OptimisticLockingFailureException.class, () -> receipts.update(first));
            assertEquals(changed, receipts.findById("first").orElseThrow());
        });
    }

    // TODO-CASE an update of an existing row fails where no row has the id, with and without a version, and writes over one that is there
    @Test
    void anUpdateOfAnExistingRowFailsWithoutTheRow() {
        application().run(context -> {
            Receipts receipts = receipts(context);
            context.getBean(JdbcTemplate.class).execute("CREATE TABLE MEMO (ID VARCHAR(16) PRIMARY KEY, NOTE VARCHAR(32) NOT NULL)");
            Memos memos = context.getBean(Memos.class);
            Memo first = memos.insert(new Memo("first", "one"));

            assertEquals(new Memo("first", "two"), memos.updateExisting(new Memo("first", "two")));
            assertEquals("two", memos.findById(first.id()).orElseThrow().note());
            Memo gone = new Memo("gone", "three");
            assertThrows(EmptyResultDataAccessException.class, () -> memos.updateExisting(gone));
            memos.update(gone);
            assertEquals(1, memos.count(), "a plain update of a row that is not there writes nothing and does not fail");

            Instant received = Instant.parse("2026-11-05T10:00:00.123456Z");
            Receipt stored = receipts.insert(new Receipt("first", received, null));
            assertEquals(1L, receipts.updateExisting(stored).version());
            assertThrows(OptimisticLockingFailureException.class, () -> receipts.updateExisting(stored));
            assertThrows(OptimisticLockingFailureException.class, () -> receipts.updateExisting(new Receipt("gone", received, 0L)));
            assertEquals(1, receipts.count());
        });
    }

    // TODO-CASE the validation before a write refuses an invalid aggregate of an insert and of an update before a row is written
    @Test
    void anInvalidAggregateIsNeverWritten() {
        try (ValidatorFactory validation = Validation.buildDefaultValidatorFactory()) {
            application()
                    .withBean(ValidatingBeforeConvert.class, () -> new ValidatingBeforeConvert(validation::getValidator, _ -> new Refused()))
                    .run(context -> {
                        Receipts receipts = receipts(context);
                        Instant received = Instant.parse("2026-11-05T10:00:00.123456Z");

                        assertThrows(Refused.class, () -> receipts.insert(new Receipt(" ", received, null)));
                        assertThrows(Refused.class, () -> receipts.update(new Receipt(" ", received, 0L)));
                        assertEquals(0, receipts.count());
                        receipts.insert(new Receipt("first", received, null));
                        assertEquals(1, receipts.count());
                    });
        }
    }

    private static final class Refused extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;
    }
}
