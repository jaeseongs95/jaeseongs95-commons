// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.PropertySourceLoader;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.veridger.adapter.junit5.VeridgerKind;

/** The loaders are registered for a whole application (here by the test resources, as the package says), so what they read must rank as Spring Boot ranks it. */
@VeridgerKind("UNIT")
class SettingsFileOrderTest {

    @TempDir
    private Path folder;

    // TODO-CASE in one class path location a .properties file ranks above a .yml file, and a profile file above both
    @Test
    @DisplayName("in one class path location a .properties file ranks above a .yml file, and a profile file above both")
    void theClassPathKeepsTheOrderOfSpringBoot() {
        theLoadersOfThisModuleComeFirst();

        assertTheOrderOfSpringBoot("classpath:/settings-order/");
    }

    // TODO-CASE in one folder of the file system a .properties file ranks above a .yml file, and a profile file above both
    @Test
    @DisplayName("in one folder of the file system a .properties file ranks above a .yml file, and a profile file above both")
    void aFolderKeepsTheOrderOfSpringBoot() throws IOException {
        theLoadersOfThisModuleComeFirst();
        for (String name : List.of("application.properties", "application.yml", "application-later.properties", "application-later.yml")) {
            try (InputStream content = Objects.requireNonNull(getClass().getResourceAsStream("/settings-order/" + name), name)) {
                Files.copy(content, folder.resolve(name));
            }
        }

        assertTheOrderOfSpringBoot(folder.toUri().toString());
    }

    /** Without the registration the loaders of Spring Boot would keep their own order, and the assertions would prove nothing. */
    private static void theLoadersOfThisModuleComeFirst() {
        List<PropertySourceLoader> loaders = SpringFactoriesLoader.forDefaultResourceLocation().load(PropertySourceLoader.class);
        assertThat(loaders.get(0)).isInstanceOf(SettingsPropertiesFileLoader.class);
        assertThat(loaders.get(1)).isInstanceOf(SettingsFileLoader.class);
    }

    private static void assertTheOrderOfSpringBoot(String location) {
        ConfigurableEnvironment plain = settingsOf(location);
        ConfigurableEnvironment profiled = settingsOf(location, "later");

        assertThat(plain.getProperty("both")).isEqualTo("properties");
        assertThat(plain.getProperty("beside")).isEqualTo("properties");
        assertThat(plain.getProperty("yml-only")).isEqualTo("yml");
        assertThat(profiled.getProperty("both")).isEqualTo("profile-properties");
        assertThat(profiled.getProperty("profiled")).isEqualTo("profile-yml");
        assertThat(profiled.getProperty("beside")).isEqualTo("properties");
    }

    private static ConfigurableEnvironment settingsOf(String location, String... profiles) {
        ConfigurableEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", Map.of("spring.config.location", location)));
        ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(), new DefaultBootstrapContext(), profiles);
        return environment;
    }
}
