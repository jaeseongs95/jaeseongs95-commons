// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.AbstractApplicationContext;

/** Registers {@link NoMessageSource} under the name the context looks for. */
@Configuration(proxyBeanMethods = false)
public class NoMessageSourceConfiguration {

    /** Creates the configuration, which the context does. */
    public NoMessageSourceConfiguration() {
    }

    /** Named as the context looks for it ({@link AbstractApplicationContext#MESSAGE_SOURCE_BEAN_NAME}). */
    @Bean(AbstractApplicationContext.MESSAGE_SOURCE_BEAN_NAME)
    MessageSource messageSource() {
        return new NoMessageSource();
    }
}
