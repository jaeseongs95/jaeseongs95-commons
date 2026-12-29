// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What the coverage check of the build logic would refuse at a run is refused here as soon as the Sonar plugin states it. */
class SonarWiringSettingsTest {
    /** The source of the plugin, without its comment lines; a test runs in the folder of its module. */
    private static final Path PLUGIN = Path.of("src", "main", "java", "io", "github", "jaeseongs95", "commons", "gradle", "SonarWiringPlugin.java");

    @ParameterizedTest
    @ValueSource(strings = {BuildLogicCoverageCheck.SKIP, BuildLogicCoverageCheck.SCANNER_SKIP, BuildLogicCoverageCheck.EXCLUSIONS, BuildLogicCoverageCheck.GLOBAL_EXCLUSIONS,
            BuildLogicCoverageCheck.INCLUSIONS, BuildLogicCoverageCheck.TEST_EXCLUSIONS, BuildLogicCoverageCheck.GLOBAL_TEST_EXCLUSIONS, BuildLogicCoverageCheck.TEST_INCLUSIONS,
            BuildLogicCoverageCheck.COVERAGE_EXCLUSIONS})
    void theSonarPluginNarrowsNothing(String setting) throws IOException {
        String code = Files.readString(PLUGIN).replaceAll("(?m)^\\s*//.*$", "");

        assertFalse(code.contains("\"" + setting + "\""), "the Sonar plugin may not configure " + setting);
    }
}
