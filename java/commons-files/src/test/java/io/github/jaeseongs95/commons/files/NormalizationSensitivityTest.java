// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.jspecify.annotations.Nullable;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.CaseSensitivity.Verdict;

@VeridgerKind("UNIT")
class NormalizationSensitivityTest {
    private static final String PREFIX = ".norm-probe-test-";
    private static final String COMPOSED = "café";
    private static final String DECOMPOSED = Normalizer.normalize(COMPOSED, Normalizer.Form.NFD);

    @TempDir
    Path work;

    /**
     * The answer found without the code under test: make a file by the composed name and ask for it by the decomposed one. Null when this platform cannot spell the name at all (a C locale
     * on Linux): there the probe has nothing to ask either.
     */
    private @Nullable Verdict oracle(Path directory) throws IOException {
        Path made;
        try {
            made = Files.createFile(directory.resolve("oracle-" + COMPOSED));
        } catch (InvalidPathException | IOException unspellable) {
            return null;
        }
        try {
            return Files.exists(directory.resolve("oracle-" + DECOMPOSED)) ? Verdict.INSENSITIVE : Verdict.SENSITIVE;
        } finally {
            Files.delete(made);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0645")
    void theFolderIsProbedAndTheAnswerIsTheFileSystemsOwn() throws IOException {
        Verdict expected = oracle(work);
        Assumptions.assumeTrue(expected != null, "this platform cannot spell the probe's letter");
        assertEquals(expected, new NormalizationSensitivity(PREFIX).probe(work));
        assertEquals(expected == Verdict.SENSITIVE, new NormalizationSensitivity(PREFIX).distinguishesForms(work));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0646")
    void aFolderWithANonAsciiEntryIsProbedByItsNameWithoutWritingAnything() throws IOException {
        Verdict expected = oracle(work);
        Assumptions.assumeTrue(expected != null, "this platform cannot spell the probe's letter");
        Files.createFile(work.resolve(COMPOSED + ".txt"));
        assertEquals(expected, NormalizationSensitivity.probeByExistingNames(work));
        try (Stream<Path> left = Files.list(work)) {
            assertEquals(List.of(COMPOSED + ".txt"), left.map(path -> Normalizer.normalize(path.getFileName().toString(), Normalizer.Form.NFC)).toList());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0647")
    void theProbeFileLeavesTheTimeOfTheFoldersLastChangeAsItWas() throws IOException {
        Assumptions.assumeTrue(oracle(work) != null, "this platform cannot spell the probe's letter");
        Path folder = Files.createDirectory(work.resolve("untouched"));
        Files.setLastModifiedTime(folder, FileTime.from(Instant.parse("2020-01-02T03:04:05Z")));
        FileTime before = Files.getLastModifiedTime(folder);

        NormalizationSensitivity.probeByProbeFile(folder, PREFIX);

        assertEquals(before, Files.getLastModifiedTime(folder));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0648")
    void theProbeFileIsMadeInTheFolderAnswersLikeTheFileSystemAndIsDeleted() throws IOException {
        Verdict expected = oracle(work);
        Assumptions.assumeTrue(expected != null, "this platform cannot spell the probe's letter");
        Path folder = Files.createDirectory(work.resolve("probed"));
        assertEquals(expected, NormalizationSensitivity.probeByProbeFile(folder, PREFIX));
        try (Stream<Path> left = Files.list(folder)) {
            assertEquals(0, left.count(), "the probe file is gone");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0649")
    void aLocationThatIsAFileOrDoesNotExistYetIsProbedThroughTheNearestExistingFolder() throws IOException {
        Verdict expected = oracle(work);
        Assumptions.assumeTrue(expected != null, "this platform cannot spell the probe's letter");
        Path file = Files.createFile(work.resolve("some.txt"));
        NormalizationSensitivity probe = new NormalizationSensitivity(PREFIX);
        assertEquals(expected, probe.probe(file));
        assertEquals(expected, probe.probe(work.resolve("not").resolve("yet").resolve("there")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0650")
    void aProbeThatCannotAnswerIsUnknownAndIsTakenAsNotDistinguishing() throws IOException {
        // A read-only file system whose names are ASCII: no entry has a letter with two spellings, and no probe file can be made.
        URI zip = URI.create("jar:" + work.resolve("ascii.zip").toUri());
        try (FileSystem writable = FileSystems.newFileSystem(zip, Map.of("create", "true"))) {
            Files.createDirectories(writable.getPath("/123/456"));
        }
        try (FileSystem readOnly = FileSystems.newFileSystem(zip, Map.of("accessMode", "readOnly"))) {
            Path folder = readOnly.getPath("/123/456");
            NormalizationSensitivity probe = new NormalizationSensitivity(PREFIX);
            assertEquals(Verdict.UNKNOWN, probe.probe(folder));
            assertFalse(probe.distinguishesForms(folder), "the strict side: two spellings are one");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0651")
    void aDefiniteAnswerIsRememberedForTheFolderAndAnUnknownOneIsNot() {
        AtomicInteger calls = new AtomicInteger();
        NormalizationSensitivity sensitive = new NormalizationSensitivity(_ -> {
            calls.incrementAndGet();
            return Verdict.SENSITIVE;
        });
        assertEquals(Verdict.SENSITIVE, sensitive.probe(work));
        assertEquals(Verdict.SENSITIVE, sensitive.probe(work));
        assertEquals(1, calls.get(), "asked once for the folder");
        assertTrue(sensitive.distinguishesForms(work));

        AtomicInteger unknownCalls = new AtomicInteger();
        NormalizationSensitivity unknown = new NormalizationSensitivity(_ -> {
            unknownCalls.incrementAndGet();
            return Verdict.UNKNOWN;
        });
        assertEquals(Verdict.UNKNOWN, unknown.probe(work));
        assertEquals(Verdict.UNKNOWN, unknown.probe(work));
        assertEquals(2, unknownCalls.get(), "an unknown answer is asked again");
    }

    /** Two folders of one volume may have two rules, so the answer of one is never given for the other. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0652")
    void theAnswerOfOneFolderIsNotGivenForAnotherOfTheSameVolume() throws IOException {
        Path first = Files.createDirectory(work.resolve("first"));
        Path second = Files.createDirectory(work.resolve("second"));
        NormalizationSensitivity probe = new NormalizationSensitivity(folder -> folder.equals(first) ? Verdict.SENSITIVE : Verdict.INSENSITIVE);
        probe.probe(first);

        Verdict ofSecond = probe.probe(second);

        assertEquals(Verdict.INSENSITIVE, ofSecond);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0653")
    void theOtherFormOfANameIsTheOneItIsNotIn() {
        assertEquals(DECOMPOSED, NormalizationSensitivity.otherForm(COMPOSED));
        assertEquals(COMPOSED, NormalizationSensitivity.otherForm(DECOMPOSED));
        String hangul = "한글";
        assertEquals(Normalizer.normalize(hangul, Normalizer.Form.NFD), NormalizationSensitivity.otherForm(hangul));
        assertNull(NormalizationSensitivity.otherForm("plain-ascii.txt"));
        assertNull(NormalizationSensitivity.otherForm("中文"), "a letter that has one spelling");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0654")
    void aTextIsComposedAndOnlyAsciiNeedsNoAnswer() {
        assertEquals(COMPOSED, NormalizationSensitivity.composed(DECOMPOSED));
        assertEquals(COMPOSED, NormalizationSensitivity.composed(COMPOSED));
        assertEquals("a/b", NormalizationSensitivity.composed("a/b"));
        assertTrue(NormalizationSensitivity.isAscii("a/b.txt"));
        assertFalse(NormalizationSensitivity.isAscii(COMPOSED));
        assertFalse(NormalizationSensitivity.isAscii(DECOMPOSED));
    }
}
