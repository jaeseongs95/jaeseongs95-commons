// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import io.github.jaeseongs95.commons.test.rules.archfixture.BadCode;
import io.github.jaeseongs95.commons.test.rules.principlefixture.PlantedSpring;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The packages that a rule takes as the own code: a name that stands for no class is refused. */
@VeridgerKind("UNIT")
class OwnCodeTest {

    private static final String RULES = "io.github.jaeseongs95.commons.test.rules";
    private static final JavaClasses CLASSES = ArchitectureRules.classesOf(BadCode.ClockNow.class,
            PlantedSpring.MakesABean.class, PlantedSpring.SampleBean.class);

    // TODO-CASE a mistyped, dotted, empty or missing package of the own classes is refused
    @Test
    void aPackageWithoutAClassBelowItIsRefused() {
        for (String wrong : List.of("io.github.jaeseongs95.commons.test.rule", RULES + ".", "",
                BadCode.class.getName() + "$ClockNow", RULES + ".handlerfixture")) {
            assertThatThrownBy(() -> OwnCode.of(CLASSES, wrong)).as(wrong).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> OwnCode.of(CLASSES, RULES, wrong)).as(wrong).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new OwnCode(CLASSES, List.of(wrong))).as(wrong)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> OwnCode.of(CLASSES)).isInstanceOf(IllegalArgumentException.class);
        assertThat(OwnCode.of(CLASSES, RULES).packages()).containsExactly(RULES);
    }

    // TODO-CASE a rule sees the own classes of every package that is given
    @Test
    void everyPackageCounts() {
        OwnCode code = OwnCode.of(CLASSES, RULES + ".archfixture", RULES + ".principlefixture");

        assertThat(ArchitectureRules.beansAreMadeByTheContainerOnly(code).evaluate(code.classes()).hasViolation()).isTrue();
    }
}
