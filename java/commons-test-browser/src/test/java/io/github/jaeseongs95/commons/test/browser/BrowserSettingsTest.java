// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.TestAbortedException;

class BrowserSettingsTest {

    // TODO-CASE Settings without a place to look for a browser or without a positive wait are refused.
    @Test
    void settingsWithoutAPlaceOrAPositiveWaitAreRefused() {
        Duration second = Duration.ofSeconds(1);
        assertThatIllegalArgumentException().isThrownBy(() -> new BrowserSettings(List.of(), second, second, second));
        assertThatIllegalArgumentException().isThrownBy(() -> new BrowserSettings(List.of("x"), Duration.ZERO, second, second));
        assertThatIllegalArgumentException().isThrownBy(() -> new BrowserSettings(List.of("x"), second, second.negated(), second));
        assertThatIllegalArgumentException().isThrownBy(() -> new BrowserSettings(List.of("x"), second, second, Duration.ZERO));
    }

    // TODO-CASE The name of the page property for violations must be a JavaScript identifier, and a change of language keeps the rest.
    @Test
    void theViolationsNameIsAnIdentifierAndTheLanguageCanBeChanged() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PageSettings("en-US", "en", "UTC", "a.b"));
        assertThatIllegalArgumentException().isThrownBy(() -> new PageSettings("en-US", "en", "UTC", "x;alert(1)"));
        assertThatIllegalArgumentException().isThrownBy(() -> new PageSettings(" ", "en", "UTC", "a"));
        assertThat(new PageSettings("en-US", "en", "UTC", "a").withLanguage("ko-KR", "ko"))
                .isEqualTo(new PageSettings("ko-KR", "ko", "UTC", "a"));
    }

    // TODO-CASE A machine without the browser fails the test, and only the method named OrSkip skips it.
    @Test
    void aMissingBrowserFailsAndOnlyOrSkipSkips(@TempDir Path work) {
        List<String> nowhere = List.of(work.toAbsolutePath().resolve("no-browser").toString());
        assertThatThrownBy(() -> HeadlessBrowser.executable(nowhere)).isInstanceOf(AssertionError.class).hasMessageContaining("no browser at");
        assertThatThrownBy(() -> HeadlessBrowser.executableOrSkip(nowhere)).isInstanceOf(TestAbortedException.class)
                .hasMessageContaining("no browser at");
    }

    // TODO-CASE A candidate that is not an absolute path of the host is passed over, never resolved against the current folder.
    @Test
    void aCandidateOfAnotherSystemIsPassedOver(@TempDir Path work) {
        String here = work.toAbsolutePath().resolve("browser").toString();
        assertThat(HeadlessBrowser.onThisHost(List.of("browser", "./browser", here))).containsExactly(here);
    }
}
