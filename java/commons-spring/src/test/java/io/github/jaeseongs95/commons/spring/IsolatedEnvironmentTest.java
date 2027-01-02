// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.MapPropertySource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The settings of one call: what the call gives, in the order of Spring Boot, and nothing of the process that runs the test. */
@VeridgerKind("UNIT")
class IsolatedEnvironmentTest {

    private static final String TOKEN = "isolated.token";

    @TempDir
    private Path folder;

    private IsolatedEnvironment environment(Map<String, String> variables, String... arguments) {
        return new IsolatedEnvironment(List.of(arguments), Map.of(), variables, List.of(), folder, "isolated-settings/");
    }

    // TODO-CASE the settings files of a call are those of its folder or the ones it names, and options and variables come before them
    @Test
    @DisplayName("the settings files of a call are those of its folder or the ones it names, and options and variables come before them")
    void theFilesOfTheCall() throws IOException {
        Files.writeString(folder.resolve("application.properties"), TOKEN + "=of the folder\n");
        Files.writeString(folder.resolve("team.yaml"), "isolated:\n  token: \"of ${TEAM}\"\n");
        Map<String, String> team = Map.of("TEAM", "the team");

        assertThat(environment(Map.of()).getProperty(TOKEN)).isEqualTo("of the folder");
        assertThat(environment(team, "--spring.config.location=team.yaml").getProperty(TOKEN)).isEqualTo("of the team");
        assertThat(environment(Map.of("TEAM", "the team", "SPRING_CONFIG_ADDITIONAL_LOCATION", "file:" + folder.resolve("team.yaml").toString().replace('\\', '/')))
                .getProperty(TOKEN)).isEqualTo("of the team");
        assertThat(environment(Map.of("ISOLATED_TOKEN", "of the variable")).getProperty(TOKEN)).isEqualTo("of the variable");
        assertThat(environment(Map.of("ISOLATED_TOKEN", "of the variable"), "--isolated.token=of the option").getProperty(TOKEN)).isEqualTo("of the option");
    }

    // TODO-CASE an environment of a call holds nothing of the system properties and variables of the process that runs it
    @Test
    @DisplayName("an environment of a call holds nothing of the system properties and variables of the process that runs it")
    void nothingOfTheProcess() {
        IsolatedEnvironment call = environment(Map.of());
        IsolatedEnvironment alone = IsolatedEnvironment.only(new MapPropertySource("given", Map.of(TOKEN, "given")));

        assertThat(alone.getProperty(TOKEN)).isEqualTo("given");
        assertThat(Stream.of("java.version", "user.dir", "user.home")).noneMatch(call::containsProperty).noneMatch(alone::containsProperty);
        assertThat(System.getenv().keySet()).noneMatch(call::containsProperty).noneMatch(alone::containsProperty);
    }

    // TODO-CASE the defaults of the application are there while the settings files are read, so a file location may use them
    @Test
    @DisplayName("the defaults of the application are there while the settings files are read, so a file location may use them")
    void theDefaultsNameAFile() throws IOException {
        Files.writeString(folder.resolve("named.properties"), TOKEN + "=of the named file\n");
        IsolatedEnvironment call = new IsolatedEnvironment(List.of("--spring.config.location=${isolated.file}"), Map.of(), Map.of(),
                List.of(new MapPropertySource("defaults", Map.of("isolated.file", "named.properties"))), folder, "isolated-settings/");

        assertThat(call.getProperty(TOKEN)).isEqualTo("of the named file");
    }

    // TODO-CASE a classpath location of a call is read under the prefix, and a name that climbs out of it is a file that is not there
    @Test
    @DisplayName("a classpath location of a call is read under the prefix, and a name that climbs out of it is a file that is not there")
    void aClassPathNameStaysUnderThePrefix() {
        assertThat(environment(Map.of(), "--spring.config.location=classpath:/application.properties").getProperty("isolated.packaged")).isEqualTo("of the prefix");

        for (String location : List.of("classpath:../outside-isolated-settings.properties", "classpath:/isolated-settings/../../outside-isolated-settings.properties",
                "classpath:/outside-isolated-settings.properties")) {
            assertThatThrownBy(() -> environment(Map.of(), "--spring.config.location=" + location))
                    .isInstanceOf(IsolatedEnvironment.RefusedSettingsException.class);
        }
    }

    // TODO-CASE a value that a file is refused for is not shown; only the kind of the failure is
    @Test
    @DisplayName("a value that a file is refused for is not shown; only the kind of the failure is")
    void aRefusedValueIsNotShown() throws IOException {
        // Spring's message of a malformed profile expression repeats the expression
        Files.writeString(folder.resolve("application.properties"), "spring.config.activate.on-profile=s3cret & b | c\n");

        assertThatThrownBy(() -> environment(Map.of())).isInstanceOf(IsolatedEnvironment.RefusedSettingsException.class)
                .hasMessage("IllegalArgumentException").hasNoCause();
    }

    // TODO-CASE a folder that is not absolute and a class path prefix that is no folder are refused
    @Test
    @DisplayName("a folder that is not absolute and a class path prefix that is no folder are refused")
    void theFolderAndThePrefix() {
        assertThatThrownBy(() -> new IsolatedEnvironment(List.of(), Map.of(), Map.of(), List.of(), Path.of("relative"), "isolated-settings/"))
                .isInstanceOf(IllegalArgumentException.class);
        for (String prefix : List.of("", "/", "isolated-settings", "/isolated-settings/", "../", "a/./")) {
            assertThatThrownBy(() -> new IsolatedEnvironment(List.of(), Map.of(), Map.of(), List.of(), folder, prefix))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
