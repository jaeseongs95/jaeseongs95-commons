// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import java.security.SecureRandom;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Fallback;
import org.springframework.util.IdGenerator;
import org.springframework.util.JdkIdGenerator;

/**
 * The one source of random bytes and of new identifiers of a context that imports this class. Every bean that needs randomness takes one of these through its constructor instead
 * of making a {@link SecureRandom} or a random UUID of its own. It is a class apart so that a context can import it alone.
 *
 * <p>Default beans are marked {@link Fallback} so consumer-defined {@link SecureRandom} or {@link IdGenerator} beans take precedence regardless of configuration import order. An
 * injection point asks for the type alone: where the application or a library of it has a source of its own, that one is the source of the context. The names of the default beans
 * ({@code commonsSecureRandom}, {@code commonsIdGenerator}) are ones no other bean is likely to have, so that such a bean does not collide with them.
 */
@Configuration(proxyBeanMethods = false)
public class RandomConfiguration {
    /** Creates the randomness configuration. */
    public RandomConfiguration() {
    }

    // @Bean: a JDK class.
    @Bean(name = "commonsSecureRandom")
    @Fallback
    SecureRandom secureRandom() {
        return new SecureRandom();
    }

    /** New identifiers: Spring's own abstraction over {@code UUID.randomUUID()}, so a test can fix them. */
    // @Bean: Spring's own interface and class.
    @Bean(name = "commonsIdGenerator")
    @Fallback
    IdGenerator idGenerator() {
        return new JdkIdGenerator();
    }
}
