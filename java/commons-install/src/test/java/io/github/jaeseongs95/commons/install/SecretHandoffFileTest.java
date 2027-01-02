// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ForeignAccess;

/** A secret handed to a command in a file. */
@VeridgerKind("UNIT")
class SecretHandoffFileTest {

    @TempDir
    Path tmp;

    // TODO-CASE the action reads the secret as one line from a file of the caller alone, which is gone afterwards
    @Test
    void theActionReadsTheLine() throws Exception {
        char[] secret = "p\u00e4ss word".toCharArray();
        AtomicReference<String> read = new AtomicReference<>();

        SecretHandoffFile.use(tmp, ".stdin-", secret, file -> {
            read.set(Files.readString(file));
            assertThat(ForeignAccess.isOwnerOnly(file)).isTrue();
        });

        assertThat(read).hasValue("p\u00e4ss word\n");
        assertThat(secret).containsExactly("p\u00e4ss word".toCharArray());
        assertThat(tmp).isEmptyDirectory();
    }

    // TODO-CASE the file and its folder are removed also when the action fails or is interrupted
    @Test
    void aFailedActionLeavesNoFile() {
        assertThatThrownBy(() -> SecretHandoffFile.use(tmp, ".stdin-", new char[] {'x'}, file -> {
            throw new IOException("command failed");
        })).hasMessage("command failed");
        assertThatThrownBy(() -> SecretHandoffFile.use(tmp, ".stdin-", new char[] {'x'}, file -> {
            throw new InterruptedException("stop");
        })).isInstanceOf(InterruptedException.class);

        assertThat(tmp).isEmptyDirectory();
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
