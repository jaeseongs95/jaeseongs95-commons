// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ByteArrayResource;

import io.github.jaeseongs95.commons.database.postgres.PostgresColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;

import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class CommonsDatabaseTypesAutoConfigurationTest {
    private static final String IMPORTS_RESOURCE =
            "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";

    private static ApplicationContextRunner runnerWithYaml(String yaml) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(CommonsDatabaseTypesAutoConfiguration.class))
                .withInitializer(context -> {
                    try {
                        List<PropertySource<?>> loaded = new YamlPropertySourceLoader()
                                .load("test-yaml", new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8)));
                        for (PropertySource<?> source : loaded) {
                            context.getEnvironment().getPropertySources().addFirst(source);
                        }
                    } catch (IOException cause) {
                        throw new IllegalStateException("Failed to load test YAML properties.", cause);
                    }
                });
    }

    @Test
    void bindsYamlDefaultsAndProductsIntoColumnTypeOverridesBean() {
        String yaml = """
                commons:
                  database:
                    types:
                      defaults:
                        varchar: "CHARACTER VARYING({length})"
                        timestamp: "TIMESTAMP WITH TIME ZONE"
                      products:
                        postgres:
                          varchar: "TEXT"
                """;
        runnerWithYaml(yaml).run(context -> {
            assertNotNull(context.getBean(CommonsDatabaseTypeProperties.class));
            ColumnTypeOverrides overrides = context.getBean(ColumnTypeOverrides.class);
            ColumnTypes postgres = overrides.applyTo("postgres", PostgresColumnTypes.INSTANCE);
            assertEquals("TEXT", postgres.varcharType(64));
            assertEquals("TIMESTAMP WITH TIME ZONE", postgres.timestampType());

            ColumnTypes other = overrides.applyTo("custom", PostgresColumnTypes.INSTANCE);
            assertEquals("CHARACTER VARYING(64)", other.varcharType(64));
            assertEquals("TIMESTAMP WITH TIME ZONE", other.timestampType());
        });
    }

    @Test
    void producesEmptyOverridesWhenNoPropertiesAreConfigured() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(CommonsDatabaseTypesAutoConfiguration.class))
                .run(context -> {
                    ColumnTypeOverrides overrides = context.getBean(ColumnTypeOverrides.class);
                    assertTrue(overrides.isEmpty());
                });
    }

    @Test
    void backsOffWhenCustomColumnTypeOverridesBeanIsPresent() {
        ColumnTypeOverrides custom = new ColumnTypeOverrides(Map.of("clob", "TEXT"), Map.of());
        runnerWithYaml("""
                commons:
                  database:
                    types:
                      defaults:
                        clob: "CLOB"
                """)
                .withBean("customOverrides", ColumnTypeOverrides.class, () -> custom)
                .run(context -> {
                    assertFalse(context.containsBean("columnTypeOverrides"));
                    assertSame(custom, context.getBean(ColumnTypeOverrides.class));
                });
    }

    @Test
    void autoConfigurationImportsListsOnlyCommonsDatabaseTypesAutoConfiguration() throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(IMPORTS_RESOURCE)) {
            assertNotNull(stream, "AutoConfiguration.imports must exist on classpath");
            List<String> lines = new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
            assertEquals(List.of(CommonsDatabaseTypesAutoConfiguration.class.getName()), lines);
        }
    }

    @Nested
    class Validation {
        @Test
        void invalidSqlTypeTemplateFailsFastWithoutEchoingRawInput() {
            String malicious = "VARCHAR(10); DROP TABLE users";
            String yaml = """
                    commons:
                      database:
                        types:
                          defaults:
                            varchar: "%s"
                    """.formatted(malicious);
            runnerWithYaml(yaml).run(context -> {
                Throwable failure = context.getStartupFailure();
                assertNotNull(failure, "Context startup must fail for an invalid SQL type template");
                Throwable root = rootCause(failure);
                assertInstanceOf(IllegalArgumentException.class, root);
                assertNoMessageContains(failure, malicious);
                assertNoMessageContains(failure, "DROP TABLE");
            });
        }

        @Test
        void negativeLengthTemplateAndProductOverrideKeyWorkProperly() {
            String yamlNegative = """
                    commons:
                      database:
                        types:
                          defaults:
                            varchar: "VARCHAR(-5)"
                    """;
            runnerWithYaml(yamlNegative).run(context -> {
                Throwable failure = context.getStartupFailure();
                assertNotNull(failure);
                assertInstanceOf(IllegalArgumentException.class, rootCause(failure));
                assertNoMessageContains(failure, "-5");
            });

            String yamlOverride = """
                    commons:
                      database:
                        types:
                          defaults:
                            decimal: "NUMERIC({precision}, {scale})"
                          products:
                            postgresql:
                              decimal: "DECIMAL({precision}, {scale})"
                    """;
            runnerWithYaml(yamlOverride).run(context -> {
                ColumnTypeOverrides overrides = context.getBean(ColumnTypeOverrides.class);
                assertEquals("DECIMAL(12, 3)", overrides.applyTo(io.github.jaeseongs95.commons.database.DatabaseProduct.POSTGRESQL).columnTypes().decimalType(12, 3));
                assertEquals("NUMERIC(12, 3)", overrides.applyTo(io.github.jaeseongs95.commons.database.DatabaseProduct.H2).columnTypes().decimalType(12, 3));
            });
        }

        private static Throwable rootCause(Throwable failure) {
            Throwable current = failure;
            while (current.getCause() != null) {
                current = current.getCause();
            }
            return current;
        }

        private static void assertNoMessageContains(Throwable failure, String forbidden) {
            Throwable current = failure;
            while (current != null) {
                String message = current.getMessage();
                if (message != null) {
                    assertFalse(message.contains(forbidden), "Exception message must not echo raw invalid SQL template");
                }
                current = current.getCause();
            }
        }
    }
}
