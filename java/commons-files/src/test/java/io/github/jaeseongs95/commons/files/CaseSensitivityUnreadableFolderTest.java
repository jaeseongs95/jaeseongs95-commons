// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.spi.FileSystemProvider;
import java.util.Iterator;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A folder that opens and then cannot be read on: the failure comes out of the iteration, not out of the opening, and the probe answers that it does not know. */
@VeridgerKind("UNIT")
class CaseSensitivityUnreadableFolderTest {
    /** The entries of a folder whose first read fails. */
    @NullMarked
    private static final class FailingEntries implements DirectoryStream<Path>, Iterator<Path> {
        @Override
        public Iterator<Path> iterator() {
            return this;
        }

        @Override
        public boolean hasNext() {
            throw new DirectoryIteratorException(new IOException("the volume went away"));
        }

        @Override
        public Path next() {
            throw new DirectoryIteratorException(new IOException("the volume went away"));
        }

        @Override
        public void close() {
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0626")
    void aFolderThatFailsWhileItIsReadGivesNoAnswer() throws IOException {
        Path folder = mock(Path.class);
        FileSystem system = mock(FileSystem.class);
        FileSystemProvider provider = mock(FileSystemProvider.class);
        when(folder.getFileSystem()).thenReturn(system);
        when(system.provider()).thenReturn(provider);
        when(provider.newDirectoryStream(eq(folder), any())).thenReturn(new FailingEntries());

        assertEquals(CaseSensitivity.Verdict.UNKNOWN, CaseSensitivity.probeByExistingNames(folder));
    }
}
