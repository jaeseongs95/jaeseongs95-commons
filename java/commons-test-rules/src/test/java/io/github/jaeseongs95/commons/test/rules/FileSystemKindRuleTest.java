// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.lang.ArchRule;
import java.util.stream.Stream;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.AsksNothingOfTheKind;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.AsksTheViews;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.ChangesThePermissions;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.MakesAPermissionAttribute;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.NamesTheViews;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.ReadsTheAttributes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rule that keeps the questions about file system kinds in the allowed packages, checked on itself. */
@VeridgerKind("UNIT")
class FileSystemKindRuleTest {

    private static final ArchRule RULE = ArchitectureRules.fileSystemKindIsAskedOnlyIn("no.package..");

    static Stream<Class<?>> theCallersTheRuleRefuses() {
        return Stream.of(AsksTheViews.class, NamesTheViews.class, ReadsTheAttributes.class, MakesAPermissionAttribute.class,
                ChangesThePermissions.class);
    }

    // TODO-CASE A class outside the allowed packages that decides by the kind of file system is refused and named.
    @ParameterizedTest
    @MethodSource("theCallersTheRuleRefuses")
    void aCallerThatDecidesByTheKindIsRefused(Class<?> caller) {
        assertThatThrownBy(() -> RULE.check(ArchitectureRules.classesOf(caller))).isInstanceOf(AssertionError.class)
                .hasMessageContaining(caller.getName());
    }

    // TODO-CASE A class that reads basic attributes and holds a mode as a value passes.
    @Test
    void aCallerThatAsksNothingOfTheKindPasses() {
        RULE.check(ArchitectureRules.classesOf(AsksNothingOfTheKind.class));
    }

    // TODO-CASE The allowed package is not a subject of the rule.
    @Test
    void theAllowedPackageIsNotASubject() {
        ArchitectureRules.fileSystemKindIsAskedOnlyIn(AsksTheViews.class.getPackageName() + "..").allowEmptyShould(true)
                .check(ArchitectureRules.classesOf(AsksTheViews.class, ChangesThePermissions.class));
    }
}
