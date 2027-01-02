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
import org.junit.jupiter.api.Test;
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

    // TODO-CASE A handler with no or two service calls, a branch or a service reached through a class is found and a clean one is not.
    @Test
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

    // TODO-CASE A finding of a handler names its source file and line.
    @Test
    void aFindingNamesTheFileAndLine() {
        assertThat(problems(FatHandler.class)).allMatch(problem -> problem.matches(".* \\(FatHandler\\.java:\\d+\\)"));
    }

    // TODO-CASE The handler methods of the classes are listed by name.
    @Test
    void theHandlersAreListed() {
        assertThat(HandlerShape.handlers(List.of(FatHandler.class), IS_HANDLER)).hasSize(14).contains("FatHandler.clean");
    }

    // TODO-CASE A walk over classes without a handler fails instead of passing.
    @Test
    void classesWithoutAHandlerAreAnError() {
        assertThatThrownBy(() -> problems(FixtureService.class)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HandlerShape.problems(List.of(), IS_HANDLER, name -> false,
                HandlerShape.Options.strict(name -> false))).isInstanceOf(IllegalArgumentException.class);
    }
}
