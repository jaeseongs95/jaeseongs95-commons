// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;

/**
 * The build of a program file: the identity that tells a resident program of one release from another. It is the protocol number, the size of the file and the checksum of its last
 * bytes. A jar ends with the directory of its entries, which has the checksum of each, so another content is another build, and a client that asks for every call does not read the
 * whole file. The same file has the same build wherever it lies and whenever it was written.
 */
public final class BuildIdentity {

    /** The bytes at the end of the file that the checksum covers, far more than the directory of a jar takes. */
    static final int END_BYTES = 1024 * 1024;

    private BuildIdentity() {
    }

    /**
     * The build of a program file.
     *
     * @param jar the file, which may lie inside a zip file system
     * @param protocol the number of the protocol between the client and the program: two that differ in it must not talk
     * @return {@code protocol-size-checksum}, the checksum in hexadecimal
     * @throws IOException when the file cannot be read
     */
    public static String of(Path jar, int protocol) throws IOException {
        try (SeekableByteChannel bytes = Files.newByteChannel(jar)) {
            long size = bytes.size();
            ByteBuffer end = ByteBuffer.allocate((int) Math.min(size, END_BYTES));
            bytes.position(size - end.capacity());
            int read = 0;
            while (end.hasRemaining() && read >= 0) {
                read = bytes.read(end);
            }
            CRC32 checksum = new CRC32();
            checksum.update(end.flip());
            return protocol + "-" + size + "-" + Long.toHexString(checksum.getValue());
        }
    }
}
