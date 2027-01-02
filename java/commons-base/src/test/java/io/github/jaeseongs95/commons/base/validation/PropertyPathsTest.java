// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.AutoClose;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class PropertyPathsTest {
    private record Row(@Min(1) int maxRows) {
    }

    private record Rows(@Valid List<Row> orderRows) {
    }

    private record Tags(List<@NotBlank String> tagNames) {
    }

    private record Disagreeing(int count) implements SelfConsistent<String> {
        @Override
        public List<String> inconsistencies() {
            return List.of("never right");
        }
    }

    private static final class Service {
        public void take(@Min(1) int pageSize, @Valid Row firstRow) {
        }
    }

    @AutoClose
    private final ValidatorFactory validation = Validation.buildDefaultValidatorFactory();

    private static <T> List<String> paths(Set<ConstraintViolation<T>> violations) {
        return violations.stream()
                .map(violation -> PropertyPaths.of(violation, name -> name.replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT)))
                .sorted()
                .toList();
    }

    // TODO-CASE the path of a violation is made of its property names, without containers and indexes
    @Test
    void theNamesOfThePropertiesMakeThePath() {
        assertEquals(List.of("order_rows.max_rows"), paths(validation.getValidator().validate(new Rows(List.of(new Row(0))))));
        assertEquals(List.of("tag_names"), paths(validation.getValidator().validate(new Tags(List.of(" ")))));
        assertEquals(List.of(""), paths(validation.getValidator().validate(new Disagreeing(1))));
    }

    // TODO-CASE a single value parameter is named by the parameter and a property of a parameter by the property
    @Test
    void aParameterWithoutAPropertyIsNamedByItself() throws NoSuchMethodException {
        Set<ConstraintViolation<Service>> violations = validation.getValidator().forExecutables()
                .validateParameters(new Service(), Service.class.getMethod("take", int.class, Row.class), new Object[] {0, new Row(0)});

        assertEquals(List.of("max_rows", "page_size"), paths(violations));
    }
}
