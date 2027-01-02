// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** {@link Reconciler} over a folder and rows in memory. */
@VeridgerKind("UNIT")
class ReconcilerTest {
    private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");
    private static final Duration GRACE = Duration.ofHours(24);
    private static final Instant PAST = NOW.minus(GRACE);
    private static final Instant YOUNG = NOW.minus(GRACE).plusSeconds(1);

    private static final class Folder implements Reconciler.Store<String> {
        private final Map<String, Instant> files = new LinkedHashMap<>();
        private final Map<String, Instant> quarantine = new LinkedHashMap<>();

        private static List<Reconciler.Stored<String>> stored(Map<String, Instant> files) {
            return files.entrySet().stream().map(file -> new Reconciler.Stored<>(file.getKey(), file.getValue())).toList();
        }

        @Override
        public List<Reconciler.Stored<String>> list() {
            return stored(files);
        }

        @Override
        public List<Reconciler.Stored<String>> listQuarantined() {
            return stored(quarantine);
        }

        @Override
        public void quarantine(String key) {
            quarantine.put(key, files.remove(key));
        }

        @Override
        public void restore(String key) {
            files.put(key, quarantine.remove(key));
        }

        @Override
        public boolean deleteQuarantined(String key) {
            return quarantine.remove(key) != null;
        }
    }

    private final Folder folder = new Folder();
    private final Map<String, Reconciler.Use> rows = new HashMap<>();
    private final Reconciler<String> reconciler = new Reconciler<>(
            keys -> keys.stream().filter(rows::containsKey).collect(Collectors.toMap(Function.identity(), rows::get)), GRACE, Clock.fixed(NOW, ZoneOffset.UTC));

    private void file(String key, Instant written, Reconciler.Use use) {
        folder.files.put(key, written);
        rows.put(key, use);
    }

    // TODO-CASE orphans and replaced files are quarantined once past the grace time and no earlier, and a run that does not move only reports it
    @Test
    void whatIsPastTheGraceIsQuarantined() throws Exception {
        file("used", PAST, Reconciler.Use.inUse());
        file("old-orphan", PAST, Reconciler.Use.unreferenced());
        file("young-orphan", YOUNG, Reconciler.Use.unreferenced());
        file("old-replaced", YOUNG, Reconciler.Use.replaced(PAST));
        file("young-replaced", PAST, Reconciler.Use.replaced(YOUNG));

        Reconciler.Report preview = reconciler.run(folder, false);
        assertThat(preview).isEqualTo(new Reconciler.Report(0, 1, 1, 1, 0));
        assertThat(folder.files).hasSize(5);

        assertThat(reconciler.run(folder, true)).isEqualTo(new Reconciler.Report(0, 1, 1, 1, 2));
        assertThat(folder.quarantine).containsOnlyKeys("old-orphan", "old-replaced");
        assertThat(folder.files).containsOnlyKeys("used", "young-orphan", "young-replaced");
        assertThat(reconciler.run(folder, false)).isEqualTo(new Reconciler.Report(0, 0, 1, 0, 2));
    }

    // TODO-CASE a quarantined file that is used again is moved back, and the purge deletes only the quarantined files that are not in use
    @Test
    void whatIsUsedAgainComesBack() throws Exception {
        file("back", PAST, Reconciler.Use.unreferenced());
        file("gone", PAST, Reconciler.Use.unreferenced());
        reconciler.run(folder, true);
        rows.put("back", Reconciler.Use.inUse());

        assertThat(reconciler.run(folder, false)).isEqualTo(new Reconciler.Report(1, 0, 0, 0, 2));
        assertThat(folder.files).isEmpty();
        assertThat(reconciler.purgeQuarantine(folder)).isEqualTo(1);
        assertThat(folder.quarantine).containsOnlyKeys("back");

        assertThat(reconciler.run(folder, true)).isEqualTo(new Reconciler.Report(1, 0, 0, 0, 0));
        assertThat(folder.files).containsOnlyKeys("back");
    }

    // TODO-CASE a file that the rows say nothing about stops the run and the purge and is neither moved nor deleted
    @Test
    void aFileWithoutAnAnswerIsLeft() {
        folder.files.put("unasked", PAST);
        folder.quarantine.put("held", PAST);

        assertThatThrownBy(() -> reconciler.run(folder, true)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reconciler.purgeQuarantine(folder)).isInstanceOf(IllegalStateException.class);

        assertThat(folder.files).containsOnlyKeys("unasked");
        assertThat(folder.quarantine).containsOnlyKeys("held");
    }

    // TODO-CASE a time of replacement belongs to a replaced file only, and a negative grace time is refused
    @Test
    void whatMakesNoSenseIsRefused() {
        assertThatThrownBy(() -> new Reconciler.Use(Reconciler.State.REPLACED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Reconciler.Use(Reconciler.State.IN_USE, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Reconciler<String>(keys -> Map.of(), Duration.ofSeconds(-1), Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
