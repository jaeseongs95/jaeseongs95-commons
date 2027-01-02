// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AutoClose;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The shared constraints as a validator runs them: which values break them and under which message key. */
@VeridgerKind("UNIT")
class ValidationConstraintsTest {
    private static final String HANGUL_FILLER = Character.toString(0x3164);

    private record Line(@HasVisibleText String text) {
    }

    private record Lines(@HasVisibleText(multiLine = true, optional = true) @Nullable String text) {
    }

    private record Count(@Between(min = 1, max = 5, path = "days") @Nullable Integer value) {
    }

    private record Range(int from, int to) implements SelfConsistent<String> {
        @Override
        public List<String> inconsistencies() {
            return from <= to ? List.of() : List.of("from after to");
        }
    }

    @AutoClose
    private final ValidatorFactory validation = Validation.buildDefaultValidatorFactory();

    private List<String> templates(Object value) {
        Set<ConstraintViolation<Object>> violations = validation.getValidator().validate(value);
        return violations.stream().map(ConstraintViolation::getMessageTemplate).toList();
    }

    // TODO-CASE a text that shows nothing or holds a character its lines may not hold breaks the constraint under its own key
    @Test
    void aTextMustShowSomething() {
        List<String> required = List.of("{commons.validation.required}");
        List<String> control = List.of("{commons.validation.control-character}");

        assertEquals(List.of(), templates(new Line("a")));
        assertEquals(required, templates(new Line("\u00A0" + HANGUL_FILLER)));
        assertEquals(required, templates(new Line("")));
        assertEquals(control, templates(new Line("a\nb")));
        assertEquals(control, templates(new Line("\u202Ea")));
        assertEquals(List.of(), templates(new Lines("a\n\tb")));
        assertEquals(List.of(), templates(new Lines(null)));
        assertEquals(required, templates(new Lines("\n")));
        assertEquals(control, templates(new Lines("a\u0000")));
    }

    // TODO-CASE a number outside both bounds is one violation and a missing number is none
    @Test
    void aNumberStaysBetweenItsBounds() {
        List<String> outOfRange = List.of("{commons.validation.out-of-range}");

        assertEquals(outOfRange, templates(new Count(0)));
        assertEquals(List.of(), templates(new Count(1)));
        assertEquals(List.of(), templates(new Count(5)));
        assertEquals(outOfRange, templates(new Count(6)));
        assertEquals(List.of(), templates(new Count(null)));
    }

    // TODO-CASE an object whose values disagree breaks the inherited constraint and tells what disagrees
    @Test
    void anObjectAgreesWithItself() {
        assertEquals(List.of(), templates(new Range(1, 2)));
        assertEquals(List.of("{commons.validation.inconsistent}"), templates(new Range(2, 1)));
        assertEquals(List.of("from after to"), new Range(2, 1).inconsistencies());
    }
}
