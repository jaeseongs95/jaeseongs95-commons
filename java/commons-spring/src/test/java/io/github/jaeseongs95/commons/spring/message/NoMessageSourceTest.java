// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class NoMessageSourceTest {

    // TODO-CASE A context with the configuration uses the source without bundles: a default message is returned and every code is unknown.
    @Test
    void theContextUsesIt() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(NoMessageSourceConfiguration.class)) {
            assertThat(context.getBean("messageSource")).isInstanceOf(NoMessageSource.class);
            assertThat(context.getMessage("any", null, "as it is", Locale.ENGLISH)).isEqualTo("as it is");
            assertThatThrownBy(() -> context.getMessage("any", null, Locale.ENGLISH)).isInstanceOf(NoSuchMessageException.class);
        }
    }

    // TODO-CASE A resolvable gives its default message, and without one the refusal names its last code.
    @Test
    void aResolvableGivesItsDefault() {
        NoMessageSource source = new NoMessageSource();

        assertThat(source.getMessage(new DefaultMessageSourceResolvable(new String[] {"a", "b"}, "d"), Locale.ENGLISH)).isEqualTo("d");
        assertThatThrownBy(() -> source.getMessage(new DefaultMessageSourceResolvable(new String[] {"first", "last"}, null, null), null))
                .isInstanceOf(NoSuchMessageException.class).hasMessageContaining("last");
    }
}
