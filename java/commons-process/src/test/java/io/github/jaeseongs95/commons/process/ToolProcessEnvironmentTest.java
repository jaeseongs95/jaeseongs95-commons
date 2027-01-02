// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the environment of a command is made of; no process is started. */
@VeridgerKind("SEC")
class ToolProcessEnvironmentTest {

    // TODO-CASE Variables that put code into a program are removed by the start of their name in any letter case, and the library path stays.
    @Test
    void variablesThatInjectCodeAreTakenOut() {
        Map<String, String> caller = Map.of("LD_PRELOAD", "a.so", "ld_audit", "b.so", "DYLD_INSERT_LIBRARIES", "c.dylib",
                "ClassPath", "d.jar", "JAVA_TOOL_OPTIONS", "-javaagent:e.jar", "APP_X", "f", "Path", "/bin", "LD_LIBRARY_PATH", "/pg/lib");

        var java = ToolProcess.Environment.inherited().removingPrefixes(EnvironmentNames.JAVA_OPTIONS).removingPrefixes(Set.of("app_"));
        var injected = ToolProcess.Environment.inherited().removingPrefixes(EnvironmentNames.CODE_INJECTION);

        assertEquals(Set.of("Path", "LD_LIBRARY_PATH"), left(caller, java));
        assertEquals(Set.of("ClassPath", "JAVA_TOOL_OPTIONS", "APP_X", "Path", "LD_LIBRARY_PATH"), left(caller, injected));
        assertThrows(IllegalArgumentException.class, () -> ToolProcess.Environment.inherited().removingPrefixes(Set.of(" ")));
    }

    private static Set<String> left(Map<String, String> caller, ToolProcess.Environment environment) {
        Map<String, String> target = new HashMap<>(caller);
        target.keySet().removeIf(environment.remove());
        return target.keySet();
    }

    // TODO-CASE Two names that differ in case only are refused where the host takes them for one variable, and kept where it does not.
    @Test
    void namesThatDifferInCaseOnlyFollowTheRuleOfTheHost() {
        Map<String, String> both = Map.of("http_proxy", "a", "HTTP_PROXY", "b");

        if (EnvironmentNames.hostIgnoresCase()) {
            assertThrows(IllegalArgumentException.class, () -> ToolProcess.Environment.empty().setting(both));
            assertEquals(Map.of("Path", "b"), ToolProcess.Environment.empty().setting(Map.of("PATH", "a")).setting(Map.of("Path", "b")).set());
        } else {
            assertEquals(both, ToolProcess.Environment.empty().setting(both).set());
        }
    }
}
