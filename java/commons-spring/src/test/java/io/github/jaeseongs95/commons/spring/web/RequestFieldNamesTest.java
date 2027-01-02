// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class RequestFieldNamesTest {

    record Attributes(String atrb01) {
    }

    record NewProject(@WireName("project_id") String id, String nameKo, Attributes attributes) {
    }

    record Folder(String nameKo, Folder parent) {
    }

    interface Projects {
        void create(String other, @RequestBody NewProject body);

        void move(@RequestBody Folder body);
    }

    /** The methods are read, never run. */
    private static final Projects PROJECTS = (Projects) Proxy.newProxyInstance(Projects.class.getClassLoader(), new Class<?>[] {Projects.class},
            (_, method, _) -> {
                throw new UnsupportedOperationException(method.getName());
            });

    // TODO-CASE A refused field is named as the request body names it: by its wire name, in camel case, inside a nested record, and in camel case when the body has none.
    @Test
    void theNameOfTheRequest() throws Exception {
        HandlerMethod create = new HandlerMethod(PROJECTS, Projects.class.getMethod("create", String.class, NewProject.class));

        assertThat(RequestFieldNames.resolve("project_id", create)).isEqualTo("id");
        assertThat(RequestFieldNames.resolve("name_ko", create)).isEqualTo("nameKo");
        assertThat(RequestFieldNames.resolve("atrb01", create)).isEqualTo("attributes.atrb01");
        assertThat(RequestFieldNames.resolve("attributes.test_cases", create)).isEqualTo("attributes.test_cases");
        assertThat(RequestFieldNames.resolve("name_ko[0].x_y", create)).isEqualTo("nameKo[0].x_y");
        assertThat(RequestFieldNames.resolve("not_there", create)).isEqualTo("notThere");
    }

    // TODO-CASE A field that a record holding another of its own type does not have is named in camel case and ends the search.
    @Test
    void aRecordThatHoldsItsOwnType() throws Exception {
        HandlerMethod move = new HandlerMethod(PROJECTS, Projects.class.getMethod("move", Folder.class));

        assertThat(RequestFieldNames.resolve("name_ko", move)).isEqualTo("nameKo");
        assertThat(RequestFieldNames.resolve("not_there", move)).isEqualTo("notThere");
    }
}
