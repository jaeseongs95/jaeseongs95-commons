// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.veridger.adapter.junit5.VeridgerKind;

/** The routes are those the mapping of Spring MVC serves. */
@VeridgerKind("UNIT")
class MappedRoutesTest {

    record Item(String name) {
    }

    @RestController
    static class Items {
        @GetMapping("/items/{id:[0-9]{3}}")
        String one() {
            return "";
        }

        @GetMapping("/range/{from}-{to}")
        String range() {
            return "";
        }

        @PostMapping("/items")
        void add(@RequestBody Item item) {
        }

        @PutMapping("/raw")
        void raw(@RequestBody String body) {
        }

        @RequestMapping("/any")
        void any() {
        }
    }

    @RestController
    static class OfALibrary {
        @GetMapping("/library")
        String page() {
            return "";
        }
    }

    // TODO-CASE Every route of the asked handlers is listed with its method, its address and whether it reads fields, and no other one.
    @Test
    void theRoutesOfTheApplicationAreListed() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Items.class, OfALibrary.class, RequestMappingHandlerMapping.class)) {
            RequestMappingHandlerMapping mapping = context.getBean(RequestMappingHandlerMapping.class);

            List<MappedRoutes.Route> routes = MappedRoutes.of(mapping, type -> type == Items.class);

            assertEquals(4 + RequestMethod.values().length, routes.size());
            assertEquals(List.of("POST /items true", "PUT /raw false"), routes.stream()
                    .filter(route -> route.writes() && !route.pattern().equals("/any")).map(route -> route + " " + route.readsFields()).toList());
            assertEquals(List.of("/items/1", "/range/1-1"),
                    routes.stream().filter(route -> route.pattern().contains("{")).map(route -> route.address("1")).toList());
            assertEquals(List.of("GET", "HEAD", "OPTIONS", "TRACE"), routes.stream()
                    .filter(route -> route.pattern().equals("/any") && !route.writes()).map(route -> route.method().name()).toList());
        }
    }

    // TODO-CASE A mapping with no route of the asked handlers fails instead of answering an empty list.
    @Test
    void noRouteFails() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Items.class, RequestMappingHandlerMapping.class)) {
            RequestMappingHandlerMapping mapping = context.getBean(RequestMappingHandlerMapping.class);

            assertThrows(AssertionError.class, () -> MappedRoutes.of(mapping, type -> type == OfALibrary.class));
        }
    }
}
