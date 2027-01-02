// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.MutableClock;

/** {@link DueFiles} over rows and files in memory. */
@VeridgerKind("UNIT")
class DueFilesTest {
    private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");
    private static final Duration AGE = Duration.ofDays(1);

    private record Row(Instant due, List<String> files) {
    }

    /** The rows: due ones are answered as a database would, by their time and then their name. */
    private static final class Rows implements DueFiles.Items<String> {
        private final Map<String, Row> rows = new LinkedHashMap<>();
        private final Set<String> readMeanwhile = new HashSet<>();
        private final List<List<String>> asked = new ArrayList<>();

        @Override
        public List<String> due(Instant now, int batch) {
            return rows.entrySet().stream().filter(row -> row.getValue().due().isBefore(now))
                    .sorted(Comparator.<Map.Entry<String, Row>, Instant>comparing(row -> row.getValue().due()).thenComparing(Map.Entry::getKey))
                    .limit(batch).map(Map.Entry::getKey).toList();
        }

        @Override
        public boolean fence(String item, Instant now) {
            return !readMeanwhile.contains(item);
        }

        @Override
        public List<String> files(String item) {
            return rows.get(item).files();
        }

        @Override
        public void purge(String item) {
            rows.remove(item);
        }

        @Override
        public void defer(String item, Instant now) {
            rows.put(item, new Row(now, rows.get(item).files()));
        }

        @Override
        public List<String> unrecorded(List<String> names) {
            asked.add(names);
            return names.stream().filter(name -> rows.values().stream().noneMatch(row -> row.files().contains(name))).toList();
        }
    }

    private static final class Folder implements DueFiles.Storage {
        private final Map<String, Instant> files = new LinkedHashMap<>();
        private final Set<String> stuck = new HashSet<>();

        @Override
        public List<DueFiles.StoredFile> list() {
            return files.entrySet().stream().map(file -> new DueFiles.StoredFile(file.getKey(), file.getValue())).toList();
        }

        @Override
        public void remove(String name) {
            if (stuck.contains(name)) {
                throw new UncheckedIOException(new IOException("held"));
            }
            files.remove(name);
        }
    }

    private final Rows rows = new Rows();
    private final Folder folder = new Folder();
    private final MutableClock clock = new MutableClock(NOW);

    private DueFiles<String> reaper(int batch) {
        return new DueFiles<>(rows, folder, AGE, batch, clock);
    }

    /** An item due so long ago, with one file of its name. */
    private void item(String name, Duration overdue) {
        rows.rows.put(name, new Row(NOW.minus(overdue), List.of(name)));
        folder.files.put(name, NOW);
    }

    // TODO-CASE items whose files cannot be deleted move behind the others, so that a full batch of them does not keep the next item from being purged
    @Test
    void stuckItemsDoNotBlockTheQueue() {
        item("a", Duration.ofHours(3));
        item("b", Duration.ofHours(2));
        item("c", Duration.ofHours(1));
        folder.stuck.addAll(List.of("a", "b"));
        DueFiles<String> reaper = reaper(2);

        assertEquals(0, reaper.reap());
        clock.advance(Duration.ofMinutes(1));

        assertEquals(1, reaper.reap());
        assertEquals(Set.of("a", "b"), rows.rows.keySet());
    }

    // TODO-CASE a file that cannot be deleted keeps its item due, and the other items and files are removed in the same run
    @Test
    void theRunGoesOnPastAFileThatCannotBeDeleted() {
        item("held", Duration.ofHours(2));
        item("free", Duration.ofHours(1));
        folder.files.put("held-orphan", NOW.minus(AGE).minusSeconds(1));
        folder.files.put("free-orphan", NOW.minus(AGE).minusSeconds(1));
        folder.stuck.addAll(List.of("held", "held-orphan"));

        assertEquals(1, reaper(10).reap());

        assertEquals(Set.of("held"), rows.rows.keySet());
        assertEquals(Set.of("held", "held-orphan"), folder.files.keySet());
        clock.advance(Duration.ofSeconds(1));
        folder.stuck.clear();
        assertEquals(1, reaper(10).reap());
        assertEquals(Set.of(), folder.files.keySet());
    }

    // TODO-CASE an item that is not due any more when it is fenced keeps its files and rows
    @Test
    void anItemThatIsNotDueAnyMoreIsKept() {
        item("read", Duration.ofHours(1));
        rows.readMeanwhile.add("read");

        assertEquals(0, reaper(10).reap());

        assertEquals(Set.of("read"), rows.rows.keySet());
        assertEquals(Set.of("read"), folder.files.keySet());
    }

    // TODO-CASE only an old file without a row is deleted, and one found to have a row is not asked about again
    @Test
    void orphansAreFoundByTheirAge() {
        rows.rows.put("later-row", new Row(NOW.plus(AGE), List.of("kept")));
        folder.files.put("kept", NOW.minus(AGE).minusSeconds(1));
        folder.files.put("young", NOW.minus(AGE));
        DueFiles<String> reaper = reaper(10);

        reaper.reap();
        reaper.reap();
        assertEquals(List.of(List.of("kept")), rows.asked);
        clock.advance(Duration.ofSeconds(1));
        reaper.reap();

        assertEquals(List.of(List.of("kept"), List.of("young")), rows.asked);
        assertEquals(Set.of("kept"), folder.files.keySet());
    }

    // TODO-CASE an age of an orphan or a batch that is not positive is refused
    @Test
    void theAgeAndTheBatchArePositive() {
        assertThrows(IllegalArgumentException.class, () -> new DueFiles<>(rows, folder, Duration.ZERO, 1, clock));
        assertThrows(IllegalArgumentException.class, () -> reaper(0));
    }
}
