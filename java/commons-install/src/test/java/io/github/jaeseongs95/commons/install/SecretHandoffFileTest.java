// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaeseongs95.commons.test.FaultFileSystem;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** A secret handed to a command in a file. */
@VeridgerKind("UNIT")
class SecretHandoffFileTest {

    @TempDir
    Path tmp;

    // TODO-CASE the action reads the secret as one line from a file of the caller alone, which is gone afterwards
    @Test
    void theActionReadsTheLine() throws Exception {
        char[] secret = "päss word".toCharArray();
        AtomicReference<@Nullable String> read = new AtomicReference<>();

        SecretHandoffFile.use(tmp, ".stdin-", secret, file -> {
            read.set(Files.readString(file));
            assertThat(ForeignAccess.isOwnerOnly(file)).isTrue();
        });

        assertThat(read).hasValue("päss word\n");
        assertThat(secret).containsExactly("päss word".toCharArray());
        assertThat(tmp).isEmptyDirectory();
    }

    // TODO-CASE the secret is written whole, and zeros over all of it, where one write takes only a part
    @Test
    void aWriteThatTakesOnlyAPartIsRepeated() throws Exception {
        AtomicReference<@Nullable String> read = new AtomicReference<>();
        AtomicReference<byte @Nullable []> left = new AtomicReference<>();
        try (FaultFileSystem faults = new FaultFileSystem(FileSystems.getDefault()).shortWrites()) {
            SecretHandoffFile.use(faults.wrap(tmp), ".stdin-", "secret".toCharArray(), file -> {
                read.set(Files.readString(file));
                faults.before(FaultFileSystem.Operation.DELETE, real -> left.set(Files.readAllBytes(real)));
            });
        }

        assertThat(read).hasValue("secret\n");
        assertThat(left.get()).containsExactly(new byte[7]);
    }

    // TODO-CASE the file and its folder are removed also when the action fails or is interrupted
    @Test
    void aFailedActionLeavesNoFile() {
        assertThatThrownBy(() -> SecretHandoffFile.use(tmp, ".stdin-", new char[] {'x'}, _ -> {
            throw new IOException("command failed");
        })).hasMessage("command failed");
        assertThatThrownBy(() -> SecretHandoffFile.use(tmp, ".stdin-", new char[] {'x'}, _ -> {
            throw new InterruptedException("stop");
        })).isInstanceOf(InterruptedException.class);

        assertThat(tmp).isEmptyDirectory();
    }

    // TODO-CASE nothing is written over or removed behind a link that has taken the place of the file's folder or of one above it
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void nothingIsOverwrittenBehindALink(boolean above) throws Exception {
        Path parent = Files.createDirectory(tmp.resolve("parent"));
        Path outside = Files.createDirectory(tmp.resolve("outside"));
        AtomicReference<@Nullable Path> behindLink = new AtomicReference<>();

        assertThatThrownBy(() -> SecretHandoffFile.use(parent, ".stdin-", "secret".toCharArray(), file -> {
            Path replaced = above ? parent : Objects.requireNonNull(file.getParent());
            Path foreign = outside.resolve(replaced.relativize(file));
            Files.createDirectories(Objects.requireNonNull(foreign.getParent()));
            behindLink.set(Files.writeString(foreign, "foreign"));
            Files.move(replaced, tmp.resolve("moved"));
            // a symbolic link, or a junction where Windows refuses one; the test fails where neither can be made
            LinkFixtures.directoryLink(replaced, outside);
        })).isInstanceOf(IOException.class).hasMessageContaining("symbolic link or reparse point");

        assertThat(Objects.requireNonNull(behindLink.get())).hasContent("foreign");
    }

    // TODO-CASE a secret that is not one line of text is refused before a file is made
    @Test
    void aSecretOfTwoLinesIsRefused() {
        for (char[] secret : new char[][] {"a\nb".toCharArray(), "a\rb".toCharArray(), {'a', '\ud800'}}) {
            assertThatThrownBy(() -> SecretHandoffFile.use(tmp, ".stdin-", secret, file -> {
                throw new AssertionError("no file for a refused secret");
            })).isInstanceOf(IOException.class);
        }
        assertThat(tmp).isEmptyDirectory();
    }
}
