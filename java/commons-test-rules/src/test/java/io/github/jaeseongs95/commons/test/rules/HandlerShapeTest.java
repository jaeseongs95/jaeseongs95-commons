// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import io.github.jaeseongs95.commons.test.rules.handlerfixture.FatHandler;
import io.github.jaeseongs95.commons.test.rules.handlerfixture.FixtureService;
import io.github.jaeseongs95.commons.test.rules.handlerfixture.Handler;
import io.github.jaeseongs95.commons.test.rules.handlerfixture.InheritingHandler;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rule about the shape of handlers, on planted and clean ones: a rule that finds nothing lets every module pass. */
@VeridgerKind("UNIT")
class HandlerShapeTest {

    private static final Predicate<Method> IS_HANDLER = method -> method.isAnnotationPresent(Handler.class);

    private static List<String> problems(Class<?> type) {
        String fixtures = FixtureService.class.getPackageName() + ".";
        return HandlerShape.problems(List.of(type), IS_HANDLER, name -> Objects.equals(FixtureService.class.getName(), name),
                HandlerShape.Options.strict(name -> name.startsWith(fixtures)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0098")
    void aHandlerThatIsNoThinAdapterIsFound() {
        List<String> problems = problems(FatHandler.class);

        assertThat(problems.stream().map(problem -> problem.substring(0, problem.indexOf(' '))).distinct().toList())
                .containsExactlyInAnyOrder("FatHandler.twoCalls", "FatHandler.methodReference", "FatHandler.noCall",
                        "FatHandler.branch", "FatHandler.ternary", "FatHandler.lambdaBranch", "FatHandler.helperCalls",
                        "FatHandler.helperBranch", "FatHandler.helperLambdaBranch", "FatHandler.collaboratorCalls",
                        "FatHandler.collaboratorDeeper");
        assertThat(problems).anyMatch(problem -> problem.startsWith("FatHandler.twoCalls calls 2 "))
                .anyMatch(problem -> problem.startsWith("FatHandler.methodReference calls 2 "))
                .anyMatch(problem -> problem.startsWith("FatHandler.helperCalls calls 2 "))
                .anyMatch(problem -> problem.startsWith("FatHandler.noCall calls 0 "))
                .anyMatch(problem -> problem.startsWith("FatHandler.branch branches "))
                .anyMatch(problem -> problem.startsWith("FatHandler.ternary branches "))
                .anyMatch(problem -> problem.startsWith("FatHandler.lambdaBranch branches "))
                .anyMatch(problem -> problem.startsWith("FatHandler.helperBranch branches "))
                .anyMatch(problem -> problem.startsWith("FatHandler.helperLambdaBranch branches "))
                .anyMatch(problem -> problem.startsWith("FatHandler.collaboratorCalls reaches an application service "))
                .anyMatch(problem -> problem.startsWith("FatHandler.collaboratorDeeper reaches an application service "))
                .noneMatch(problem -> problem.startsWith("FatHandler.clean "))
                .noneMatch(problem -> problem.startsWith("FatHandler.cleanPresenter "))
                .noneMatch(problem -> problem.startsWith("FatHandler.cleanHelper "));
    }

    // TODO-CASE a second service call or a branch in what a handler or its presenter inherits is found
    @Test
    void whatIsInheritedCounts() {
        List<String> problems = problems(InheritingHandler.class);

        assertThat(problems.stream().map(problem -> problem.substring(0, problem.indexOf(' '))).distinct().toList())
                .containsExactlyInAnyOrder("InheritingHandler.inheritedCalls", "InheritingHandler.superCalls",
                        "InheritingHandler.inheritedReference", "InheritingHandler.inheritedBranch",
                        "InheritingHandler.overriddenBranch", "InheritingHandler.defaultCalls",
                        "InheritingHandler.collaboratorInherited");
        assertThat(problems).anyMatch(problem -> problem.startsWith("InheritingHandler.inheritedCalls calls 2 "))
                .anyMatch(problem -> problem.startsWith("InheritingHandler.superCalls calls 2 "))
                .anyMatch(problem -> problem.startsWith("InheritingHandler.inheritedReference calls 2 "))
                .anyMatch(problem -> problem.startsWith("InheritingHandler.defaultCalls calls 2 "))
                .anyMatch(problem -> problem.startsWith("InheritingHandler.inheritedBranch branches "))
                .anyMatch(problem -> problem.startsWith("InheritingHandler.overriddenBranch branches "))
                .anyMatch(problem -> problem.startsWith(
                        "InheritingHandler.collaboratorInherited reaches an application service "));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0099")
    void aFindingNamesTheFileAndLine() {
        assertThat(problems(FatHandler.class)).isNotEmpty().allMatch(problem -> problem.matches(".* \\(FatHandler\\.java:\\d+\\)"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0100")
    void theHandlersAreListed() {
        assertThat(HandlerShape.handlers(List.of(FatHandler.class), IS_HANDLER)).hasSize(14).contains("FatHandler.clean");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0101")
    void classesWithoutAHandlerAreAnError() {
        assertThatThrownBy(() -> problems(FixtureService.class)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HandlerShape.problems(List.of(), IS_HANDLER, _ -> false,
                HandlerShape.Options.strict(_ -> false))).isInstanceOf(IllegalArgumentException.class);
    }
}
