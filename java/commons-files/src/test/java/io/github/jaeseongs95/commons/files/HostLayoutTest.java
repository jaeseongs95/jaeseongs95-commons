// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.assertj.core.api.Assertions.assertThat;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

@VeridgerKind("UNIT")
class HostLayoutTest {

    private static final HostLayout.Settings WINDOWS = new HostLayout.Settings("C:/ProgramData/", "/etc");
    private static final HostLayout.Settings POSIX = new HostLayout.Settings("/etc/", "");

    private static HostLayout.Settings of(@Nullable String programData, String... folders) {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            for (String folder : folders) {
                files.add(files.path(folder), true);
            }
            return HostLayout.settings(files, programData);
        }
    }

    // TODO-CASE A ProgramData variable that is not blank means the Windows layout.
    @Test
    void theProgramDataVariableMeansWindows() {
        assertThat(of("C:\\ProgramData")).isEqualTo(WINDOWS);
        assertThat(of("C:\\ProgramData", "/etc")).isEqualTo(WINDOWS);
    }

    // TODO-CASE Without the variable the folders of the host tell the layout: Windows only where C:/ProgramData is there and /etc is not.
    @Test
    void withoutTheVariableTheFoldersTellTheLayout() {
        assertThat(of(null, "C:/ProgramData")).isEqualTo(WINDOWS);
        assertThat(of("   ", "C:/ProgramData", "/etc")).isEqualTo(POSIX);
        assertThat(of("", "/etc")).isEqualTo(POSIX);
        assertThat(of(null)).isEqualTo(POSIX);
    }
}
