// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The environment that a test gives a child process holds one variable of each name, whatever the case in which the shell that started the tests handed the names down
 * ({@link ChildEnvironment}).
 */
@VeridgerKind("UNIT")
class ChildEnvironmentTest {

    private static List<String> namesLike(Map<String, String> environment, String name) {
        return environment.keySet().stream().filter(name::equalsIgnoreCase).sorted().toList();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0204")
    void replacesTheNamesOfAnotherCase() {
        Map<String, String> environment = new HashMap<>(Map.of("PROGRAMFILES", "C:/inherited", "programfiles", "C:/lower",
                "ProgramW6432", "C:/w6432", "TEMP", "C:/temp", "PATH", "C:/bin"));

        ChildEnvironment.put(environment, "ProgramFiles", "C:/test");
        ChildEnvironment.putAll(environment, Map.of("Path", "C:/test-bin", "temp", "C:/test-temp"));

        assertThat(namesLike(environment, "ProgramFiles")).containsExactly("ProgramFiles");
        assertThat(namesLike(environment, "PATH")).containsExactly("Path");
        assertThat(namesLike(environment, "TEMP")).containsExactly("temp");
        assertThat(environment).containsExactlyInAnyOrderEntriesOf(Map.of("ProgramFiles", "C:/test", "Path", "C:/test-bin",
                "temp", "C:/test-temp", "ProgramW6432", "C:/w6432"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0205")
    void addsAMissingVariable() {
        Map<String, String> environment = new HashMap<>(Map.of("SYSTEMROOT", "C:/Windows", "ProgramFiles(x86)", "C:/x86"));

        ChildEnvironment.put(environment, "LOCALAPPDATA", "C:/test-local");
        ChildEnvironment.putAll(environment, Map.of());

        assertThat(environment).containsExactlyInAnyOrderEntriesOf(Map.of("SYSTEMROOT", "C:/Windows", "ProgramFiles(x86)", "C:/x86",
                "LOCALAPPDATA", "C:/test-local"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0206")
    void removesTheNamesOfEveryCase() {
        Map<String, String> environment = new HashMap<>(Map.of("PSMODULEPATH", "C:/modules", "psmodulepath", "C:/lower",
                "classpath", "C:/leak.jar", "Java_Tool_Options", "-Dleak=1", "_java_options", "-Dleak=2",
                "JDK_JAVA_OPTIONS", "-Dleak=3", "PATH", "C:/bin", "PSModulePathOther", "C:/kept"));

        ChildEnvironment.remove(environment, "PSModulePath");
        ChildEnvironment.remove(environment, ChildEnvironment.JVM_OPTION_VARIABLES);
        ChildEnvironment.remove(environment, "NOT_THERE");

        assertThat(environment).containsExactlyInAnyOrderEntriesOf(Map.of("PATH", "C:/bin", "PSModulePathOther", "C:/kept"));
        assertThat(ChildEnvironment.JVM_OPTION_VARIABLES).containsExactly("CLASSPATH", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS",
                "JDK_JAVA_OPTIONS");
    }
}
