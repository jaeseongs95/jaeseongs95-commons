// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.slf4j.event.Level;
import org.springframework.mock.env.MockEnvironment;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Deprecation;
import io.github.jaeseongs95.commons.base.Deprecations;
import io.github.jaeseongs95.commons.base.StableVersion;
import io.github.jaeseongs95.commons.test.LogCapture;

/** The log of the deprecated settings that a configuration sets. */
@VeridgerKind("UNIT")
class DeprecatedSettingsWarningsTest {

    private enum Kind {
        SETTING, TOOL
    }

    private static final Deprecations<Kind> LIST = new Deprecations<>(List.of(
            new Deprecation<>(Kind.SETTING, "sample.old.key", StableVersion.parse("15.1.0"), "sample.new.key"),
            new Deprecation<>(Kind.SETTING, "sample.unset.key", StableVersion.parse("15.1.0"), "sample.other.key"),
            new Deprecation<>(Kind.TOOL, "sample_old", StableVersion.parse("15.1.0"), "sample_new")));

    // TODO-CASE a deprecated setting that is set is logged once with since, the removing major version and its replacement; an unset one and other kinds are not
    @Test
    void aSetDeprecatedSettingIsLogged() {
        MockEnvironment environment = new MockEnvironment().withProperty("sample.old.key", "x").withProperty("sample_old", "y");
        String warning = "the setting sample.old.key is deprecated since 15.1.0 and will be removed in 16.0.0; use sample.new.key instead";

        try (LogCapture logged = LogCapture.of(Level.WARN, DeprecatedSettingsWarnings.class)) {
            assertThat(new DeprecatedSettingsWarnings(environment, LIST, Kind.SETTING).warnings()).containsExactly(warning);
            assertThat(logged.messages()).containsExactly(warning);
        }
    }
}
