// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.security.SecureRandom;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.util.IdGenerator;

class RandomConfigurationTest {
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
}
