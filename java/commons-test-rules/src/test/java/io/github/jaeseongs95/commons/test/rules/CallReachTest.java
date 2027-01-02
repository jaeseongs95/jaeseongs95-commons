// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaClasses;
import io.github.jaeseongs95.commons.test.rules.reachfixture.Reach;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The two walks to a call, on the same samples. */
@VeridgerKind("UNIT")
class CallReachTest {

    private static final JavaClasses SAMPLES = ArchitectureRules.classesWithTests(Reach.class.getPackageName());
    private static final Predicate<AccessTarget> HIT = target -> target.getOwner().isEquivalentTo(Reach.Target.class)
            && "hit".equals(target.getName());

    private static boolean reaches(CallReach walk, Class<?> start) {
        return walk.reaches(SAMPLES.get(start).getMethod("run"), HIT);
    }

    // TODO-CASE both walks follow calls, method references and anonymous classes, and neither finds what is not there
    @Test
    void whatCertainlyRunsIsFollowedByBoth() {
        for (CallReach walk : List.of(CallReach.byCalls(type -> true), CallReach.byAnyCode(type -> true))) {
            assertThat(List.of(Reach.Direct.class, Reach.ThroughAMethod.class, Reach.ByAReference.class,
                    Reach.ByAnAnonymousClass.class)).allSatisfy(start -> assertThat(reaches(walk, start))
                            .as(start.getSimpleName()).isTrue());
            assertThat(reaches(walk, Reach.Never.class)).isFalse();
        }
    }

    // TODO-CASE only the wide walk follows constructors, overrides and the code that filled a field
    @Test
    void whatMayRunIsFollowedByTheWideWalkOnly() {
        assertThat(List.of(Reach.ByAConstructor.class, Reach.ByAnOverride.class, Reach.ByAField.class))
                .allSatisfy(start -> {
                    assertThat(reaches(CallReach.byAnyCode(type -> true), start)).as(start.getSimpleName()).isTrue();
                    assertThat(reaches(CallReach.byCalls(type -> true), start)).as(start.getSimpleName()).isFalse();
                });
    }

    // TODO-CASE a walk does not go into a class outside the given ones but still asks about the calls of the start
    @Test
    void theWalkStaysWithin() {
        for (CallReach walk : List.of(CallReach.byCalls(type -> false), CallReach.byAnyCode(type -> false))) {
            assertThat(reaches(walk, Reach.ThroughAMethod.class)).isFalse();
            assertThat(reaches(walk, Reach.Direct.class)).isTrue();
        }
    }
}
