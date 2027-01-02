// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.Objects;

/** A folder in which another account swaps a new file for its own one right before the file is moved by its path. */
public final class SwappedFile {
    private SwappedFile() {
    }

    /** Writes a file into the folder, whose paths belong to the file system with the swap. */
    @FunctionalInterface
    public interface Write {
        /**
         * Writes.
         *
         * @param folder the folder to write into
         * @throws Exception as the code under test fails
         */
        void into(Path folder) throws Exception;
    }

    /**
     * Requires {@code write} to put its own content into place ({@code written}), or to be refused because the file changed, on a host where the swap cannot be kept out. A success
     * with the other content is the failure this looks for.
     *
     * @param folder the real folder written into
     * @param write the write under test
     * @param written asserts that the content of the write is in place
     * @param refusalText what the text of a refusal (its message, or that of one of its causes) holds
     * @throws AssertionError if {@code written} fails, or {@code write} fails with another refusal
     */
    public static void assertNeverInstalled(Path folder, Write write, Runnable written, String refusalText) {
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(refusalText, "refusalText");
        FaultFileSystem swapping = new FaultFileSystem(folder.getFileSystem()).swapsBeforeMove("of another account");
        try {
            write.into(swapping.wrap(folder));
        } catch (Throwable refused) {
            StringWriter trace = new StringWriter();
            refused.printStackTrace(new PrintWriter(trace));
            assertTrue(trace.toString().contains(refusalText), () -> "the write failed, but not with \"" + refusalText + "\": " + trace);
            return;
        }
        written.run();
    }
}
