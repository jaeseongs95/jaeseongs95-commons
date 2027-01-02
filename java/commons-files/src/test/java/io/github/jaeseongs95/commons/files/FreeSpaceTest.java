// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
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
    void whatDoesNotFitIsRefused(@TempDir Path folder) throws IOException {
        assertThatCode(() -> FreeSpace.require(folder, 10, _ -> 10)).doesNotThrowAnyException();
        assertThatThrownBy(() -> FreeSpace.require(folder, 11, _ -> 10)).isInstanceOf(FileSystemException.class)
                .hasMessageContaining("10 bytes free").hasMessageContaining("needs 11").hasMessageContaining(folder.toString());
        // no volume has that many bytes free, so the look at the volume itself refuses it
        assertThat(FreeSpace.OF_THE_VOLUME.bytes(folder)).isPositive();
        assertThatThrownBy(() -> FreeSpace.require(folder, Long.MAX_VALUE, FreeSpace.OF_THE_VOLUME)).isInstanceOf(FileSystemException.class);
    }
}
