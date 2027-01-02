// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ArchitectureRulesImportTest {

    private static final String RULES = "io.github.jaeseongs95.commons.test.rules";

    // TODO-CASE The production classes of a package are imported once and hold no test class.
    @Test
    @DisplayName("the production classes of a package tree are imported once per JVM and hold no test class")
    void productionClassesAreImportedOnce() {
        JavaClasses first = ArchitectureRules.productionClasses(RULES);

        assertThat(ArchitectureRules.productionClasses(RULES)).isSameAs(first);
        assertThat(first.contain(CodingScan.class)).isTrue();
        assertThat(first.contain(ArchitectureRulesImportTest.class)).isFalse();
    }

    // TODO-CASE The classes with tests of a package are imported once, apart from the production classes.
    @Test
    @DisplayName("the classes with the tests of a package tree are imported once per JVM, apart from the production classes, and hold the test classes")
    void classesWithTestsAreImportedOnce() {
        JavaClasses first = ArchitectureRules.classesWithTests(RULES);

        assertThat(ArchitectureRules.classesWithTests(RULES)).isSameAs(first)
                .isNotSameAs(ArchitectureRules.productionClasses(RULES));
        assertThat(first.contain(ArchitectureRulesImportTest.class)).isTrue();
        assertThat(first.contain(CodingScan.class)).isTrue();
    }

    // TODO-CASE Named classes are imported as they are each time.
    @Test
    @DisplayName("named classes are imported as they are, each time: just those classes")
    void namedClassesAreImportedAsTheyAre() {
        JavaClasses classes = ArchitectureRules.classesOf(CodingScan.class, ArchitectureRulesImportTest.class);

        assertThat(classes).hasSize(2);
        assertThat(ArchitectureRules.classesOf(CodingScan.class)).isNotSameAs(ArchitectureRules.classesOf(CodingScan.class));
    }

    // TODO-CASE An import that finds no class fails.
    @Test
    void anImportOfNoClassFails(@TempDir Path folder) {
        assertThatThrownBy(() -> ArchitectureRules.productionClasses("no.such.pkg")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ArchitectureRules.classesWithTests("no.such.pkg")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ArchitectureRules.classesOf()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ArchitectureRules.compiledClasses(List.of(folder))).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE A class of a test source set is told apart from one of the main source set.
    @Test
    void testCodeIsToldByTheFolderOfItsClassFile() {
        JavaClasses classes = ArchitectureRules.classesOf(CodingScan.class, ArchitectureRulesImportTest.class);

        assertThat(ArchitectureRules.isTestCode(classes.get(ArchitectureRulesImportTest.class))).isTrue();
        assertThat(ArchitectureRules.isTestCode(classes.get(CodingScan.class))).isFalse();
    }
}
