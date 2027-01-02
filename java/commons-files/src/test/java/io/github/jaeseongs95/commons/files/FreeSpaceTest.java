// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.FileSystemException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The look at the free space before a copy. */
@VeridgerKind("UNIT")
class FreeSpaceTest {

    // TODO-CASE a copy that needs one byte more than is free is refused with both numbers, and one that just fits passes
    @Test
    void whatDoesNotFitIsRefused(@TempDir Path folder) {
        assertThatCode(() -> FreeSpace.require(folder, 10, asked -> 10)).doesNotThrowAnyException();
        assertThatThrownBy(() -> FreeSpace.require(folder, 11, asked -> 10)).isInstanceOf(FileSystemException.class)
                .hasMessageContaining("10 bytes free").hasMessageContaining("needs 11").hasMessageContaining(folder.toString());
        assertThatCode(() -> FreeSpace.require(folder, 0, FreeSpace.OF_THE_VOLUME)).doesNotThrowAnyException();
    }
}
