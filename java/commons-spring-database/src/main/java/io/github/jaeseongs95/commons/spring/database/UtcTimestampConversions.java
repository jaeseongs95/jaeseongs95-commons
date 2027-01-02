// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import javax.sql.DataSource;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.data.jdbc.autoconfigure.DataJdbcRepositoriesAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jdbc.core.convert.JdbcCustomConversions;
import org.springframework.data.jdbc.core.dialect.JdbcDialect;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;

/**
 * The conversions of the entities ({@link EntityConverters}: the times of {@link UtcTimestampColumns}, plus the content columns when a {@link ContentColumnCodec} bean is present)
 * for an application that uses Boot's configuration of Spring Data JDBC, which has no place to add a converter and steps aside for a {@link JdbcCustomConversions} that is there
 * before it. An application with an {@code AbstractJdbcConfiguration} of its own names the converters in {@code userConverters()} instead, and then nothing is made here.
 *
 * <p>The application states the precision of its {@code TIMESTAMP} columns as a {@link Timestamps} bean ({@code new Timestamps(ChronoUnit.MICROS)}); there is no default, and the
 * context does not start without it.
 *
 * <p>This class is not registered for auto-configuration: an application that wants it names it with {@code @ImportAutoConfiguration}. It needs Spring Boot's Data JDBC module
 * ({@code spring-boot-data-jdbc}) on the application's class path.
 */
@AutoConfiguration(
        before = DataJdbcRepositoriesAutoConfiguration.class,
        afterName = {
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration"
        })
@ConditionalOnClass({JdbcCustomConversions.class, JdbcDialect.class})
public class UtcTimestampConversions {
    /** Creates the auto-configuration for entity JDBC custom conversions. */
    public UtcTimestampConversions() {
    }

    /**
     * Registers entity JDBC custom conversions using the available {@link ContentColumnCodec}
     * when present, or UTC timestamp conversions alone otherwise.
     *
     * <p>{@code @Lazy}: the dialect may be asked from a connection that is not there while the
     * context starts.
     */
    @Bean
    @Lazy
    @ConditionalOnBean(DataSource.class)
    @ConditionalOnMissingBean
    JdbcCustomConversions utcTimestampConversions(
            ObjectProvider<JdbcDialect> dialectProvider,
            ObjectProvider<ContentColumnCodec> codecProvider,
            Timestamps timestamps) {
        JdbcDialect dialect = dialectProvider.getObject();
        ContentColumnCodec codec = codecProvider.getIfAvailable();
        return JdbcCustomConversions.of(
                dialect,
                codec != null ? EntityConverters.of(codec, timestamps) : UtcTimestampColumns.converters(timestamps));
    }
}
