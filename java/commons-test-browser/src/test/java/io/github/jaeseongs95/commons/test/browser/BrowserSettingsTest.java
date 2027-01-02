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
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class BrowserSettingsTest {

    @Test
    @VeridgerCase("CF-TC-UNIT-0492")
    void settingsWithoutAPlaceOrAPositiveWaitAreRefused() {
        Duration second = Duration.ofSeconds(1);
        assertThatIllegalArgumentException().isThrownBy(() -> new BrowserSettings(List.of(), second, second, second));
        assertThatIllegalArgumentException().isThrownBy(() -> new BrowserSettings(List.of("x"), Duration.ZERO, second, second));
        assertThatIllegalArgumentException().isThrownBy(() -> new BrowserSettings(List.of("x"), second, second.negated(), second));
        assertThatIllegalArgumentException().isThrownBy(() -> new BrowserSettings(List.of("x"), second, second, Duration.ZERO));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0493")
    void theViolationsNameIsAnIdentifierAndTheLanguageCanBeChanged() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PageSettings("en-US", "en", "UTC", "a.b"));
        assertThatIllegalArgumentException().isThrownBy(() -> new PageSettings("en-US", "en", "UTC", "x;alert(1)"));
        assertThatIllegalArgumentException().isThrownBy(() -> new PageSettings(" ", "en", "UTC", "a"));
        assertThat(new PageSettings("en-US", "en", "UTC", "a").withLanguage("ko-KR", "ko"))
                .isEqualTo(new PageSettings("ko-KR", "ko", "UTC", "a"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0494")
    void aMissingBrowserFailsAndOnlyOrSkipSkips(@TempDir Path work) {
        List<String> nowhere = List.of(work.toAbsolutePath().resolve("no-browser").toString());
        assertThatThrownBy(() -> HeadlessBrowser.executable(nowhere)).isInstanceOf(AssertionError.class).hasMessageContaining("no browser at");
        assertThatThrownBy(() -> HeadlessBrowser.executableOrSkip(nowhere)).isInstanceOf(TestAbortedException.class)
                .hasMessageContaining("no browser at");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0495")
    void aCandidateOfAnotherSystemIsPassedOver(@TempDir Path work) {
        String here = work.toAbsolutePath().resolve("browser").toString();
        assertThat(HeadlessBrowser.onThisHost(List.of("browser", "./browser", here))).containsExactly(here);
    }
}
