// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.jaeseongs95.commons.test.rules.SourceRules;

public final class Main {
    public static void main(String[] args) throws IOException {
        Path passing = Files.createDirectories(Path.of("work", "passing"));
        Files.writeString(passing.resolve("Passing.java"), """
                class Passing {
                    private final Object part;

                    Passing(Object part) {
                        this.part = part;
                    }
                }
                """);
        Path violating = Files.createDirectories(Path.of("work", "violating"));
        Files.writeString(violating.resolve("Violating.java"), """
                class Violating {
                    @Autowired
                    private Object part;
                }
                """);
        System.out.println("e2e.rule.passing=" + SourceRules.injectionAnnotations(passing).size());
        System.out.println("e2e.rule.violating=" + SourceRules.injectionAnnotations(violating).size());
    }
}
