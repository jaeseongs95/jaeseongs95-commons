// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.security.SecureRandom;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.util.IdGenerator;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class RandomConfigurationTest {
    private static final SecureRandom IMPORTED_RANDOM = new SecureRandom();
    private static final UUID IMPORTED_UUID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final IdGenerator IMPORTED_GENERATOR = () -> IMPORTED_UUID;

    @Configuration(proxyBeanMethods = false)
    static class CustomRandomConfig {
        @Bean
        SecureRandom customRandom() {
            return IMPORTED_RANDOM;
        }

        @Bean
        IdGenerator customIdGenerator() {
            return IMPORTED_GENERATOR;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import({RandomConfiguration.class, CustomRandomConfig.class})
    static class RandomBeforeCustomConfig {
    }

    @Configuration(proxyBeanMethods = false)
    @Import({CustomRandomConfig.class, RandomConfiguration.class})
    static class CustomBeforeRandomConfig {
    }

    @Configuration(proxyBeanMethods = false)
    static class OnlyCustomRandomConfig {
        @Bean
        SecureRandom customRandom() {
            return IMPORTED_RANDOM;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class OnlyCustomIdGeneratorConfig {
        @Bean
        IdGenerator customIdGenerator() {
            return IMPORTED_GENERATOR;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class TwoCustomRandomsConfig {
        @Bean
        SecureRandom randomOne() {
            return new SecureRandom();
        }

        @Bean
        SecureRandom randomTwo() {
            return new SecureRandom();
        }
    }

    @Test
    void backsOffWhenCustomConfigurationIsImportedAfterOrBeforeRandomConfiguration() {
        new ApplicationContextRunner()
                .withUserConfiguration(RandomBeforeCustomConfig.class)
                .run(context -> {
                    assertSame(IMPORTED_RANDOM, context.getBean(SecureRandom.class));
                    assertSame(IMPORTED_GENERATOR, context.getBean(IdGenerator.class));
                    assertSame(IMPORTED_UUID, context.getBean(IdGenerator.class).generateId());
                });
        new ApplicationContextRunner()
                .withUserConfiguration(CustomBeforeRandomConfig.class)
                .run(context -> {
                    assertSame(IMPORTED_RANDOM, context.getBean(SecureRandom.class));
                    assertSame(IMPORTED_GENERATOR, context.getBean(IdGenerator.class));
                    assertSame(IMPORTED_UUID, context.getBean(IdGenerator.class).generateId());
                });
    }

    @Test
    void supportsPartialOverrideAndSurfacesAmbiguousCustomRandomBeans() {
        new ApplicationContextRunner()
                .withUserConfiguration(RandomConfiguration.class, OnlyCustomRandomConfig.class)
                .run(context -> {
                    assertSame(IMPORTED_RANDOM, context.getBean(SecureRandom.class));
                    assertNotNull(context.getBean(IdGenerator.class));
                    assertNotEquals(IMPORTED_UUID, context.getBean(IdGenerator.class).generateId());
                });
        new ApplicationContextRunner()
                .withUserConfiguration(RandomConfiguration.class, OnlyCustomIdGeneratorConfig.class)
                .run(context -> {
                    assertNotNull(context.getBean(SecureRandom.class));
                    assertSame(IMPORTED_GENERATOR, context.getBean(IdGenerator.class));
                });
        new ApplicationContextRunner()
                .withUserConfiguration(RandomConfiguration.class, TwoCustomRandomsConfig.class)
                .run(context -> org.junit.jupiter.api.Assertions.assertThrows(
                        org.springframework.beans.factory.NoUniqueBeanDefinitionException.class,
                        () -> context.getBean(SecureRandom.class)));
    }
    static final class NeedsRandom {
        private final SecureRandom random;

        NeedsRandom(SecureRandom random) {
            this.random = random;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ModuleWithItsOwnRandomConfig {
        @Bean
        SecureRandom secureRandom() {
            return IMPORTED_RANDOM;
        }

        @Bean
        IdGenerator idGenerator() {
            return IMPORTED_GENERATOR;
        }
    }

    // TODO-CASE a second random source under the usual bean name neither collides with the default nor leaves two to choose from
    @Test
    void aSourceUnderTheUsualNameIsTheSourceOfTheContext() {
        new ApplicationContextRunner()
                .withUserConfiguration(RandomConfiguration.class, ModuleWithItsOwnRandomConfig.class)
                .withBean(NeedsRandom.class)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertSame(IMPORTED_RANDOM, context.getBean(NeedsRandom.class).random);
                    assertSame(IMPORTED_GENERATOR, context.getBean(IdGenerator.class));
                });
    }

    // TODO-CASE two random sources of the application stop an injection by type instead of one being picked silently
    @Test
    void twoSourcesOfTheApplicationStopAnInjectionByType() {
        new ApplicationContextRunner()
                .withUserConfiguration(RandomConfiguration.class, TwoCustomRandomsConfig.class)
                .withBean(NeedsRandom.class)
                .run(context -> assertInstanceOf(NoUniqueBeanDefinitionException.class, NestedExceptionUtils.getMostSpecificCause(context.getStartupFailure())));
    }

    @Test
    void registersSecureRandomAndIdGeneratorBeans() {
        new ApplicationContextRunner()
                .withUserConfiguration(RandomConfiguration.class)
                .run(context -> {
                    SecureRandom random = context.getBean(SecureRandom.class);
                    IdGenerator generator = context.getBean(IdGenerator.class);
                    assertNotNull(random);
                    assertNotNull(generator);
                    UUID first = generator.generateId();
                    UUID second = generator.generateId();
                    assertNotNull(first);
                    assertNotEquals(first, second);
                });
    }

    @Test
    void backsOffWhenCustomSecureRandomOrIdGeneratorBeansArePresent() {
        SecureRandom customRandom = new SecureRandom();
        UUID fixed = UUID.fromString("00000000-0000-0000-0000-000000000001");
        IdGenerator customGenerator = () -> fixed;
        new ApplicationContextRunner()
                .withUserConfiguration(RandomConfiguration.class)
                .withBean("customRandom", SecureRandom.class, () -> customRandom)
                .withBean("customIdGenerator", IdGenerator.class, () -> customGenerator)
                .run(context -> {
                    assertSame(customRandom, context.getBean(SecureRandom.class));
                    assertSame(customGenerator, context.getBean(IdGenerator.class));
                    assertSame(fixed, context.getBean(IdGenerator.class).generateId());
                });
    }
}
