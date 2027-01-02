// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web.inertia;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@VeridgerKind("UNIT")
class RecordModelIntrospectorTest {

    record Item(String text, String tokenHash, @JsonIgnore String kept) {
        public boolean isText() {
            return !text.isEmpty();
        }

        public int remaining() {
            return parts().size();
        }

        public List<String> parts() {
            return List.of(text);
        }
    }

    // TODO-CASE A record of the model is written with every component and its plain derived values, and never with a hidden member or a derived list.
    @Test
    void whatAPageReadsOfARecord() {
        JsonMapper json = JsonMapper.builder()
                .annotationIntrospector(new RecordModelIntrospector("io.github.jaeseongs95.commons.spring.web.", Pattern.compile("tokenHash")))
                .build();

        JsonNode item = json.valueToTree(new Item("a", "secret", "k"));

        assertThat(item.propertyNames()).containsExactlyInAnyOrder("text", "kept", "isText", "remaining");
        assertThat(item.path("isText").asBoolean(false)).isTrue();
        assertThat(item.path("remaining").asInt()).isEqualTo(1);
    }

    // TODO-CASE A record outside the model keeps the rules of Jackson, but a hidden member stays hidden.
    @Test
    void outsideTheModel() {
        JsonMapper json = JsonMapper.builder()
                .annotationIntrospector(new RecordModelIntrospector("com.example.", Pattern.compile("tokenHash")))
                .build();

        JsonNode item = json.valueToTree(new Item("b", "other secret", "l"));

        assertThat(item.propertyNames()).containsExactlyInAnyOrder("text");
    }
}
