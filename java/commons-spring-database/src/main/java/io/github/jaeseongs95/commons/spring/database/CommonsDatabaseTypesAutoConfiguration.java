// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;

/**
 * Auto-configuration that binds {@code commons.database.types} properties into a validated
 * {@link ColumnTypeOverrides} bean when the application does not provide its own.
 */
@AutoConfiguration
@ConditionalOnClass(ColumnTypeOverrides.class)
@EnableConfigurationProperties(CommonsDatabaseTypeProperties.class)
public class CommonsDatabaseTypesAutoConfiguration {
    /** Creates the auto-configuration for database column type overrides. */
    public CommonsDatabaseTypesAutoConfiguration() {
    }

    /**
     * Builds the validated {@link ColumnTypeOverrides} bean from
     * {@link CommonsDatabaseTypeProperties}.
     *
     * @param properties bound {@code commons.database.types} properties
     * @return validated immutable {@link ColumnTypeOverrides}
     * @throws IllegalArgumentException if any configured override is invalid
     */
    @Bean
    @ConditionalOnMissingBean
    ColumnTypeOverrides columnTypeOverrides(CommonsDatabaseTypeProperties properties) {
        return properties.toOverrides();
    }
}
