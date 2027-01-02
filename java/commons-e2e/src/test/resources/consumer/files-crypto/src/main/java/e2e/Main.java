// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Map;

import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.crypto.LocalFileSealer;
import io.github.jaeseongs95.commons.crypto.LocalPrivateStorage;
import io.github.jaeseongs95.commons.crypto.SealedValue;
import io.github.jaeseongs95.commons.crypto.SecretName;
import io.github.jaeseongs95.commons.files.AtomicFiles;

public final class Main {
    public static void main(String[] args) throws IOException {
        Path folder = Files.createDirectories(Path.of("work").toAbsolutePath());
        Path keyFile = folder.resolve("keys").resolve("data.key");
        Path stored = folder.resolve("token.sealed");
        SecretName name = new SecretName("token");
        Map<String, String> data = Map.of("use", "e2e");

        SealedValue sealed = sealer(keyFile).seal(name, "correct horse".getBytes(StandardCharsets.UTF_8), data);
        Path draft = AtomicFiles.createDraft(stored);
        Files.writeString(draft, sealed.text());
        AtomicFiles.replace(draft, stored);

        String text = Files.readString(stored);
        System.out.println("e2e.plaintext.in.file=" + text.contains("correct horse"));
        byte[] opened = sealer(keyFile).open(new SealedValue(text), name, data);
        System.out.println("e2e.opened=" + new String(opened, StandardCharsets.UTF_8));
    }

    private static LocalFileSealer sealer(Path keyFile) throws IOException {
        OwnerOnly ownerOnly = new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(keyFile, "e2e-owner-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        return new LocalFileSealer(keyFile, new SecureRandom(), new LocalPrivateStorage(ownerOnly, LocalPrivateStorage.ReadCheck.NONE, 1024, (_, attributes) -> attributes.fileKey()), "e2e");
    }
}
