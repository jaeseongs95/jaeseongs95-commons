// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser.Device;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** How the parts of a walk share it out, and how what is wrong is told. */
@VeridgerKind("UNIT")
class WalkReportTest {

    // TODO-CASE A defect seen in two windows is one text with the screen, both windows, the presses and how to see it again.
    @Test
    void aDefectOfTwoWindowsIsOneText() {
        Window wide = new Window(Device.DESKTOP, 1366, 768);
        Window phone = new Window(Device.PHONE, 360, 800);
        String detail = "d".repeat(500);
        List<String> trail = List.of("Copy  ", "k".repeat(200));
        WalkReport report = new WalkReport(List.of(new Finding("keys /keys", wide, trail, "covered", detail),
                new Finding("keys /keys", phone, trail, "covered", detail)), Map.of(), List.of(), List.of(), Set.of(), Set.of());

        assertThat(report.describe(one -> "run " + one.screen())).containsExactly("[keys /keys] [DESKTOP 1366x768] pressed: Copy   > "
                + "k".repeat(200) + "\n  covered: " + detail + "\n  also in: PHONE 360x800\n  again: run keys /keys");
    }

    // TODO-CASE The parts of a list hold each entry once, and a text that names no part is refused.
    @Test
    void thePartsOfAListHoldEachEntryOnce() {
        List<Integer> all = IntStream.range(0, 11).boxed().toList();

        assertThat(IntStream.rangeClosed(1, 4).boxed().flatMap(index -> Part.parse(index + "/4").of(all).stream()))
                .containsExactlyInAnyOrderElementsOf(all);
        assertThat(Part.parse("2/4").of(all)).containsExactly(1, 5, 9);
        assertThat(Part.whole().of(all)).isEqualTo(all);
        assertThatIllegalArgumentException().isThrownBy(() -> Part.parse("5/4"));
        assertThatIllegalArgumentException().isThrownBy(() -> Part.parse("1"));
        assertThatIllegalArgumentException().isThrownBy(() -> Part.parse("one/2"));
    }
}
