// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

import javax.crypto.spec.SecretKeySpec;

import io.github.jaeseongs95.commons.crypto.SegmentCipher;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.securefiles.OwnFiles;
import io.github.jaeseongs95.commons.segmentstore.SegmentStore;

/** Writes one file of one chunk into a store, finishes it and reads it back. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws IOException, NoSuchAlgorithmException {
        Path work = Files.createDirectories(Path.of("work")).toRealPath();
        AccessPolicy policy = AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(work.resolve("probe"), "e2e-owner-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS);
        FileProtection protection = FileProtection.select(work, (_, _) -> policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING).orElseThrow();
        // Every run writes a store of its own, since a finished file takes no more chunks.
        Path root = Files.createTempDirectory(work, "store").resolve("files");
        SegmentStore store = new SegmentStore(root, new OwnFiles(protection), new SegmentCipher(new SecureRandom()),
                new SegmentStore.Options("orphans", 4096, 0, true));
        store.prepare();

        byte[] plain = "e2e segment".getBytes(StandardCharsets.UTF_8);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(plain);
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        SecretKeySpec key = new SecretKeySpec(keyBytes, "AES");
        String name = "0a1b2c3d";
        SegmentStore.Blob blob = new SegmentStore.Blob(name.substring(0, 2), name, SegmentCipher.aadPrefix(name));

        long stored = store.append(blob, key, 0, 0, plain, digest);
        store.finish(blob, key, stored, 1, plain.length, digest);
        System.out.println("e2e.segment=" + new String(store.read(blob, key, 0, 4096).data(), StandardCharsets.UTF_8));
    }
}
