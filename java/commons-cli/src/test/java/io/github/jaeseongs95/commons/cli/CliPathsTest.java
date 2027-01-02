// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.PathGuards;

@VeridgerKind("UNIT")
class CliPathsTest {

    /** The same identity at every look of one file, also on a host whose attributes give none. */
    private static final PathGuards.FileKeys KEYS = (file, _) -> file.toString();

    // TODO-CASE A small UTF-8 file is read without its byte order mark, and one that is no UTF-8 is refused.
    @Test
    void textIsReadStrictly(@TempDir Path temp) throws IOException {
        Path good = Files.writeString(temp.toRealPath().resolve("good"), "\uFEFF한 글", StandardCharsets.UTF_8);
        Path bad = Files.write(temp.toRealPath().resolve("bad"), new byte[] {'a', (byte) 0xC3});

        assertThat(CliPaths.readText(good, 100, KEYS)).isEqualTo("한 글");
        assertThatThrownBy(() -> CliPaths.readText(bad, 100, KEYS)).isInstanceOf(CharacterCodingException.class);
    }

    // TODO-CASE A path of a person is made absolute, and a refused one is a usage error with the code of the command.
    @Test
    void aRefusedPathIsAUsageError() {
        assertThat(CliPaths.given("a", CliError.INVALID_OPTION_VALUE)).isAbsolute().endsWith(Path.of("a"));
        assertThatThrownBy(() -> CliPaths.given(" ", CliError.INVALID_OPTION_VALUE))
                .isInstanceOfSatisfying(UsageException.class, refusal -> assertThat(refusal.code()).isEqualTo(CliError.INVALID_OPTION_VALUE));
    }
}
