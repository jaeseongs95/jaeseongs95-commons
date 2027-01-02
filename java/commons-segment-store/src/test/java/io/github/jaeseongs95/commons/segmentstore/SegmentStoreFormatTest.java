// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.segmentstore;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.crypto.SegmentCipher;

/** The bytes of a file on disk are fixed: files that were written before have to open. */
@VeridgerKind("UNIT")
class SegmentStoreFormatTest {

    private static final String FIRST_NAME = "0123456789abcdef0123456789abcdef";
    private static final String SECOND_NAME = "fedcba9876543210fedcba9876543210";
    private static final byte[] FIRST = "first chunk".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SECOND = "second".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path work;

    /** The IV is 100, 101, ... for every segment, so that the bytes can be compared. */
    private static SecureRandom fixedIv() {
        return new SecureRandom() {
            @Override
            public void nextBytes(byte[] bytes) {
                for (int i = 0; i < bytes.length; i++) {
                    bytes[i] = (byte) (100 + i);
                }
            }
        };
    }

    // TODO-CASE The bytes of an appended, finished and rekeyed file are the fixed ones, computed apart from this code from the documented layout.
    @Test
    void theBytesOfAFileOnDiskAreFixed() throws IOException {
        Path root = work.resolve("store");
        SegmentStore store = new SegmentStore(root, Stores.files(work), new SegmentCipher(fixedIv()), Stores.options(true));
        SegmentStore.Blob first = Stores.blob(FIRST_NAME);
        SegmentStore.Blob second = Stores.blob(SECOND_NAME);
        HexFormat hex = HexFormat.of();
        byte[] written = Stores.joined(hex.parseHex("000000276465666768696a6b6c6d6e6f2e72ac150dc935f64b0c34276272004640fb8095d7096a5b80a5e6"),
                hex.parseHex("000000226465666768696a6b6c6d6e6f3b7ebd09178dadd82b4ff4b4154df22ebfe8e075e9b1"), hex.parseHex("0000001c6465666768696a6b6c6d6e6f77b1aeb28617d17599f1dd055d013fd4"));
        byte[] rekeyed = Stores.joined(hex.parseHex("000000276465666768696a6b6c6d6e6fd304fca0ab9197a5a93ab41632ecc459dd4937e1f9fec0535ae35f"),
                hex.parseHex("000000226465666768696a6b6c6d6e6fc608edbcb1d5a628ce1d77a023efb55859381df08811"), hex.parseHex("0000001c6465666768696a6b6c6d6e6ff70400262da3ee5686a9576737217cbd"));

        Stores.write(store, first, Stores.key(0), FIRST, SECOND);
        assertArrayEquals(written, Files.readAllBytes(Stores.fileOf(root, first)));
        assertEquals(new SegmentStore.Content(17, "2552b3109416ca39a400fe94909a6ac5e6c3e6375008c4a813974b93fb9a3ab7"), store.verify(first, Stores.key(0)));

        store.rekey(first, Stores.key(0), second, Stores.key(32));
        assertArrayEquals(rekeyed, Files.readAllBytes(Stores.fileOf(root, second)));
    }
}
