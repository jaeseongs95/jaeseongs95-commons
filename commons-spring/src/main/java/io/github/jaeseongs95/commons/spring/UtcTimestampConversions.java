// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.data.jdbc.autoconfigure.DataJdbcRepositoriesAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jdbc.core.convert.JdbcCustomConversions;
import org.springframework.data.jdbc.core.dialect.JdbcDialect;

import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;

/**
 * The conversions of the entities ({@link EntityConverters}: the times of {@link UtcTimestampColumns} and the content columns through the application's codec) for an application that uses Boot's configuration of Spring Data JDBC, which has no
 * place to add a converter and steps aside for a {@link JdbcCustomConversions} that is there before it. An application with an {@code AbstractJdbcConfiguration} of its own names the
 * converters in {@code userConverters()} instead, and then nothing is made here.
 *
 * <p>This class is not registered for auto-configuration: an application that wants it names it with {@code @ImportAutoConfiguration}. It needs Spring Boot's Data JDBC module
 * ({@code spring-boot-data-jdbc}) on the application's class path.
 */
@AutoConfiguration(before = DataJdbcRepositoriesAutoConfiguration.class)
public class UtcTimestampConversions {
    /** Creates the auto-configuration for entity JDBC custom conversions. */
    public UtcTimestampConversions() {
    }

    /** {@code @Lazy}: the dialect may be asked from a connection that is not there while the context starts. */
    // @Bean: Spring Data's own class, made from the dialect the context has.
    @Bean
    @Lazy
    @ConditionalOnMissingBean
    JdbcCustomConversions utcTimestampConversions(JdbcDialect dialect, ContentColumnCodec codec) {
        return JdbcCustomConversions.of(dialect, EntityConverters.of(codec));
    }
}
