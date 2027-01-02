// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;

import io.github.jaeseongs95.commons.test.ChildJvm;

import org.veridger.adapter.junit5.VeridgerKind;

/** The report of a start a settings file stopped. It configures the logging of its JVM, so it runs in a JVM of its own. */
@VeridgerKind("UNIT")
class UnreadableSettingsReporterTest {

    /** What an application makes: the names of its logging configuration and of its words. */
    static final class Reporter extends UnreadableSettingsReporter {
        Reporter() {
            super("classpath:settings-report/logback.xml", "settings-report/messages", "settings.file");
        }
    }

    /** Loads the file named by the argument and reports the refusal, wrapped as a start wraps it. */
    public static final class Start {
        public static void main(String[] args) {
            Locale.setDefault(Locale.ENGLISH);
            try {
                new SettingsFileLoader().load("local.yaml", new FileSystemResource(args[0]));
            } catch (UnreadableSettingsException refused) {
                System.out.println("reported " + new Reporter().reportException(new IllegalStateException("start failed", refused)));
            }
        }
    }

    // TODO-CASE the reporter says file, line and reason through the logging of the application, without the text of the file or a stack trace
    @Test
    void theRefusalIsReportedWithTheNamesOfTheApplication(@TempDir Path folder) throws Exception {
        Path file = Files.writeString(folder.resolve("local.yaml"), "Sup3rSecret: 1\nSup3rSecret: 2\n");

        ChildJvm.Result result = ChildJvm.running(Start.class).arguments(file.toString()).run();

        assertThat(result.exitCode()).as(result.output()).isZero();
        assertThat(result.output()).contains("reported true", "report unreadable ", "local.yaml", " at 2", "duplicate key")
                .doesNotContain("Sup3rSecret", "\tat ");
    }

    // TODO-CASE a failure that no settings file caused is left to the reporting of Spring Boot
    @Test
    void anotherFailureIsLeftToSpringBoot() {
        assertThat(new Reporter().reportException(new IllegalStateException("start failed"))).isFalse();
    }
}
