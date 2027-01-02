// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What a walk did and found.
 *
 * @param findings everything that is wrong, each once for each window it was seen in
 * @param opened how many parts of each kind were opened: {@code tab}, {@code dialog}, {@code menu}, {@code fold} and
 *        {@code changed}, a press that changed what is shown in its place
 * @param walked the screens and windows that were walked
 * @param nothingToOpen those of them in which there was nothing to open
 * @param enabled the controls that were seen switched on
 * @param disabled the controls that were seen switched off
 */
public record WalkReport(List<Finding> findings, Map<String, Integer> opened, List<Unit> walked, List<Unit> nothingToOpen,
        Set<Control> enabled, Set<Control> disabled) {

    /** Copies what it is given, in its order. */
    public WalkReport {
        findings = List.copyOf(findings);
        opened = Collections.unmodifiableMap(new LinkedHashMap<>(opened));
        walked = List.copyOf(walked);
        nothingToOpen = List.copyOf(nothingToOpen);
        enabled = Collections.unmodifiableSet(new LinkedHashSet<>(enabled));
        disabled = Collections.unmodifiableSet(new LinkedHashSet<>(disabled));
    }

    /**
     * One text for each thing that is wrong: the screen and the first window it was seen in, what was pressed to get there,
     * what is wrong, every other window it was seen in and how to see it again. Nothing is left out or shortened.
     *
     * @param again tells how to see a finding again, such as the command that walks only its screen in its window
     * @return the texts, empty when nothing is wrong
     */
    public List<String> describe(Function<Finding, String> again) {
        record Same(String screen, List<String> trail, String check, String detail) {
        }
        Map<Same, List<Finding>> grouped = findings.stream().collect(Collectors.groupingBy(
                one -> new Same(one.screen(), one.trail(), one.check(), one.detail()), LinkedHashMap::new, Collectors.toList()));
        List<String> texts = new ArrayList<>();
        grouped.forEach((same, seen) -> {
            Finding first = seen.getFirst();
            StringBuilder text = new StringBuilder("[").append(same.screen()).append("] [").append(first.window())
                    .append("] pressed: ").append(same.trail().isEmpty() ? "(nothing)" : String.join(" > ", same.trail()))
                    .append("\n  ").append(same.check()).append(": ").append(same.detail());
            List<String> others = seen.stream().map(Finding::window).distinct().skip(1).map(Window::toString).toList();
            if (!others.isEmpty()) {
                text.append("\n  also in: ").append(String.join(", ", others));
            }
            texts.add(text.append("\n  again: ").append(again.apply(first)).toString());
        });
        return List.copyOf(texts);
    }
}
