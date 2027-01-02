// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;
import io.github.jaeseongs95.commons.test.rules.modelfixture.Catches;
import io.github.jaeseongs95.commons.test.rules.modelfixture.ConstantTimeCheck;
import io.github.jaeseongs95.commons.test.rules.modelfixture.LeakyTokenCheck;
import io.github.jaeseongs95.commons.test.rules.modelfixture.Money;
import io.github.jaeseongs95.commons.test.rules.modelfixture.PlainModel;
import io.github.jaeseongs95.commons.test.rules.modelfixture.Side;
import io.github.jaeseongs95.commons.test.rules.modelfixture.SwitchOverEnum;
import io.github.jaeseongs95.commons.test.rules.modelfixture.WrongTimes;
import io.github.jaeseongs95.commons.test.rules.webfixture.Advice;
import io.github.jaeseongs95.commons.test.rules.webfixture.HandlingController;
import io.github.jaeseongs95.commons.test.rules.webfixture.PassingFilter;
import io.github.jaeseongs95.commons.test.rules.webfixture.WritingFilter;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rules of the models, of secrets and of the web layer against planted violations and clean samples. */
@VeridgerKind("UNIT")
class ModelAndWebRulesTest {

    private static final String MODELS = "..modelfixture..";

    private static JavaClasses of(Class<?>... types) {
        return ArchitectureRules.classesOf(types);
    }

    private static void fails(ArchRule rule, JavaClasses classes, String named) {
        assertThatThrownBy(() -> rule.check(classes)).isInstanceOf(AssertionError.class).hasMessageContaining(named);
    }

    // TODO-CASE a handwritten class among the models is refused; records, enums, interfaces and generated classes are not
    @Test
    void aModelIsARecordAnEnumOrAnInterface() {
        ArchRule rule = ArchitectureRules.typesAreRecordsEnumsOrInterfaces(MODELS);

        assertThatCode(() -> rule.check(of(Money.class, Side.class, SwitchOverEnum.class))).doesNotThrowAnyException();
        fails(rule, of(Money.class, PlainModel.class), "PlainModel");
        assertThatThrownBy(ArchitectureRules::typesAreRecordsEnumsOrInterfaces).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a plain comparison of a secret is refused and a constant time one is not
    @Test
    void aSecretIsNotComparedByTheOrdinaryMethods() {
        ArchRule rule = ArchitectureRules.noPlainSecretComparison(MODELS);

        assertThatCode(() -> rule.check(of(ConstantTimeCheck.class))).doesNotThrowAnyException();
        fails(rule, of(LeakyTokenCheck.class), "LeakyTokenCheck");
        assertThatThrownBy(ArchitectureRules::noPlainSecretComparison).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a time that is no Instant, or a field named at that is no time, is refused
    @Test
    void timesAreInstants() {
        ArchRule rule = ArchitectureRules.timesAreInstants(MODELS);

        assertThatCode(() -> rule.check(of(Money.class))).doesNotThrowAnyException();
        fails(rule, of(WrongTimes.class), "day");
        fails(rule, of(WrongTimes.class), "createdAt");
        assertThatThrownBy(() -> ArchitectureRules.timesAreInstants(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a catch of the named type is found outside the allowed packages only
    @Test
    void aTypeIsCaughtInItsBoundaryOnly() {
        JavaClasses classes = of(Catches.class);

        assertThatCode(() -> ArchitectureRules.noCodeCatches(NumberFormatException.class, MODELS).check(
                of(Catches.class, PassingFilter.class))).doesNotThrowAnyException();
        fails(ArchitectureRules.noCodeCatches(NumberFormatException.class), classes, "Catches");
        assertThatCode(() -> ArchitectureRules.noCodeCatches(java.sql.SQLException.class).check(classes))
                .doesNotThrowAnyException();
    }

    // TODO-CASE only the given advice handles errors, and it must be among the classes
    @Test
    void thereIsOneErrorAdvice() {
        ArchRule rule = ArchitectureRules.oneErrorAdvice(Advice.class);

        assertThatCode(() -> rule.check(of(Advice.class, PassingFilter.class))).doesNotThrowAnyException();
        fails(rule, of(Advice.class, HandlingController.class), "HandlingController");
        fails(rule, of(PassingFilter.class), "is not among the classes");
    }

    // TODO-CASE a filter that is no component, or writes a response body, is refused
    @Test
    void filtersAreComponentsAndWriteNoBody() {
        assertThatCode(() -> ArchitectureRules.filtersAreComponents().check(of(PassingFilter.class)))
                .doesNotThrowAnyException();
        fails(ArchitectureRules.filtersAreComponents(), of(WritingFilter.class), "WritingFilter");

        ArchRule bodies = ArchitectureRules.noResponseBodyWrites("..webfixture..");
        assertThatCode(() -> bodies.check(of(PassingFilter.class))).doesNotThrowAnyException();
        fails(bodies, of(WritingFilter.class), "getWriter");
        assertThatThrownBy(ArchitectureRules::noResponseBodyWrites).isInstanceOf(IllegalArgumentException.class);
    }
}
