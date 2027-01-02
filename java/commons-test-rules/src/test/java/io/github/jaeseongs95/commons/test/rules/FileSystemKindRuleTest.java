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
import io.github.jaeseongs95.commons.test.rules.filekindfixture.ReadsAnAttribute;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.ReadsTheAttributes;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.SetsAnAttribute;
import io.github.jaeseongs95.commons.test.rules.filekindfixture.SetsTheOwner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rule that keeps the questions about file system kinds in the allowed packages, checked on itself. */
@VeridgerKind("UNIT")
class FileSystemKindRuleTest {

    private static final ArchRule RULE = ArchitectureRules.fileSystemKindIsAskedOnlyIn("no.package..");

    static Stream<Class<?>> theCallersTheRuleRefuses() {
        return Stream.of(AsksTheViews.class, NamesTheViews.class, ReadsTheAttributes.class, MakesAPermissionAttribute.class,
                ChangesThePermissions.class, ReadsAnAttribute.class, SetsAnAttribute.class, SetsTheOwner.class);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0095")
    @MethodSource("theCallersTheRuleRefuses")
    void aCallerThatDecidesByTheKindIsRefused(Class<?> caller) {
        assertThatThrownBy(() -> RULE.check(ArchitectureRules.classesOf(caller))).isInstanceOf(AssertionError.class)
                .hasMessageContaining(caller.getName());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0096")
    void aCallerThatAsksNothingOfTheKindPasses() {
        RULE.check(ArchitectureRules.classesOf(AsksNothingOfTheKind.class));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0097")
    void theAllowedPackageIsNotASubject() {
        ArchitectureRules.fileSystemKindIsAskedOnlyIn(AsksTheViews.class.getPackageName() + "..").allowEmptyShould(true)
                .check(ArchitectureRules.classesOf(AsksTheViews.class, ChangesThePermissions.class));
    }
}
