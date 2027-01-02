// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.Serial;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.veridger.adapter.junit5.VeridgerKind;

import tools.jackson.databind.json.JsonMapper;

@VeridgerKind("UNIT")
class StrictRequestBodiesTest {

    record Attribute(String name, Integer order) {
    }

    record Item(String title, List<Attribute> attributes) {
    }

    static class Refused extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        Refused(String message, Exception cause) {
            super(message, cause);
        }
    }

    @RestController
    static class Items {
        @PostMapping("/checked")
        String checked(@RequestBody Item item) {
            return item.title() + " " + item.attributes().size();
        }

        @PostMapping("/loose")
        String loose(@RequestBody Item item) {
            return item.title();
        }

        @ExceptionHandler(Refused.class)
        @ResponseStatus(HttpStatus.BAD_REQUEST)
        String refused(Refused refused) {
            return refused.getMessage();
        }
    }

    private static final StrictRequestBodies.Refusal REFUSAL = new StrictRequestBodies.Refusal() {
        @Override
        public RuntimeException unknown(String path, Exception cause) {
            return new Refused("unknown " + path, cause);
        }

        @Override
        public RuntimeException wrongType(String path, String typeName, Exception cause) {
            return new Refused("wrong " + path + " " + typeName, cause);
        }
    };

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Items())
            .setControllerAdvice(new StrictRequestBodies(JsonMapper.builder().build(), REFUSAL,
                    parameter -> "checked".equals(parameter.getExecutable().getName())))
            .build();

    private MockHttpServletResponse send(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }

    // TODO-CASE A checked body binds as before, an unknown field and a wrong type are refused with their paths, and a body that is no JSON is a bad request.
    @Test
    void unknownFieldsAndWrongTypesAreNamed() throws Exception {
        assertThat(send("/checked", "{\"title\":\"t\",\"attributes\":[{\"name\":\"a\",\"order\":1}]}").getContentAsString()).isEqualTo("t 1");
        assertThat(send("/checked", "{\"title\":\"t\",\"attributes\":[{\"nam\":\"a\"}]}").getContentAsString()).isEqualTo("unknown attributes[0].nam");
        assertThat(send("/checked", "{\"titel\":\"t\"}").getContentAsString()).isEqualTo("unknown titel");
        assertThat(send("/checked", "{\"attributes\":[{\"order\":\"first\"}]}").getContentAsString()).isEqualTo("wrong attributes[0].order Integer");
        assertThat(send("/checked", "[").getStatus()).isEqualTo(400);
        assertThat(send("/checked", "7").getStatus()).isEqualTo(400);
    }

    // TODO-CASE The check applies only to the parameters the application names.
    @Test
    void otherBodiesAreNotChecked() throws Exception {
        assertThat(send("/loose", "{\"title\":\"t\",\"extra\":1}").getContentAsString()).isEqualTo("t");
    }
}
