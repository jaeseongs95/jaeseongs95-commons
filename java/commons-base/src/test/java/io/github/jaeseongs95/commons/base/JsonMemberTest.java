// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The member of a JSON object that a program without a JSON library looks at. */
@VeridgerKind("UNIT")
class JsonMemberTest {

    static Stream<Arguments> messages() {
        return Stream.of(
                Arguments.argumentSet("a number", "{\"id\":7,\"method\":\"x\"}", "7"),
                Arguments.argumentSet("a text at the end, with spaces", " { \"method\" : \"x\" , \"id\" : \"a-1\" } ", "\"a-1\""),
                Arguments.argumentSet("a text with the signs of JSON", "{\"id\":\"a,}\\\"\\\\\",\"x\":1}", "\"a,}\\\"\\\\\""),
                Arguments.argumentSet("an object", "{\"id\":{\"a\":[1,2]},\"x\":1}", "{\"a\":[1,2]}"),
                Arguments.argumentSet("the member of an inner object before it", "{\"params\":{\"id\":1,\"a\":[{\"id\":2}]},\"id\":3}", "3"),
                Arguments.argumentSet("its name as a value before it", "{\"method\":\"id\",\"id\":3}", "3"),
                Arguments.argumentSet("its name written with an escape", "{\"\\u0069d\":7,\"method\":\"x\"}", "7"),
                Arguments.argumentSet("another name whose escapes are cut", "{\"i\\u006\":1,\"id\":7}", "7"),
                Arguments.argumentSet("no value of its own", "{\"id\":null}", "null"),
                Arguments.argumentSet("another name that ends with it", "{\"grid\":1,\"ids\":2,\"id\":3}", "3"));
    }

    // TODO-CASE The value of a member comes as it stands in the message, whatever stands before it.
    @ParameterizedTest
    @MethodSource("messages")
    void theValueOfTheMember(String message, String value) {
        assertThat(JsonMember.of(message, "id")).isEqualTo(value);
    }

    static Stream<Arguments> withoutTheMember() {
        return Stream.of(
                Arguments.argumentSet("only an inner object has it", "{\"params\":{\"id\":1}}"),
                Arguments.argumentSet("a list", "[{\"id\":1}]"),
                Arguments.argumentSet("a list with its name", "[\"id\",1]"),
                Arguments.argumentSet("a message that is cut in the value", "{\"id\":1"),
                Arguments.argumentSet("a message that is cut in a text", "{\"id\":\"a\\"),
                Arguments.argumentSet("a message that is cut after the member", "{\"id\":7,\"x\":"),
                Arguments.argumentSet("a message that is cut after a comma", "{\"id\":7,"),
                Arguments.argumentSet("text after the object", "{\"id\":7} x"),
                Arguments.argumentSet("a second end", "{\"id\":7}}"),
                Arguments.argumentSet("the end of a list closes it", "{\"id\":7]"),
                Arguments.argumentSet("a member without a value", "{\"id\":}"),
                Arguments.argumentSet("a member without a value before another one", "{\"id\": ,\"method\":\"x\"}"),
                Arguments.argumentSet("nothing", ""));
    }

    // TODO-CASE A message without the member has no value, and neither has one that is cut or followed by other text.
    @ParameterizedTest
    @MethodSource("withoutTheMember")
    void noValue(String message) {
        assertThat(JsonMember.of(message, "id")).isNull();
    }

    // TODO-CASE Two texts are the same value however they are escaped, and a text is never the same as a number.
    @Test
    void theSameValue() {
        assertThat(JsonMember.same("\"a/\\u00e9\\n\\\"\"", "\"a\\/é\\u000a\\u0022\"")).isTrue();
        assertThat(JsonMember.same("7", "7")).isTrue();
        assertThat(JsonMember.same("\"7\"", "7")).isFalse();
        assertThat(JsonMember.same("7", null)).isFalse();
        assertThat(JsonMember.plain("\"notifications\\/initialized\"")).isEqualTo("\"notifications/initialized\"");
    }
}
