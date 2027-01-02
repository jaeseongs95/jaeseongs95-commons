// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Only the redirect with the state of a sign-in decides it. */
@VeridgerKind("SEC")
class LoopbackCallbacksTest {
    private final LoopbackCallbacks<String> callbacks = new LoopbackCallbacks<>();

    private static LoopbackCallbacks.Reply<String> reply(LoopbackCallbacks.Kind kind, String context) {
        return new LoopbackCallbacks.Reply<>(kind, context);
    }

    // TODO-CASE the redirect address answers nobody while no sign-in waits
    @Test
    void nothingIsAnsweredWithoutASignIn() {
        assertThat(callbacks.expected()).isFalse();
        assertThat(callbacks.receive("GET", "code=c&state=s")).isEmpty();
        try (LoopbackCallbacks.SignIn<String> _ = callbacks.open("s", "context")) {
            assertThat(callbacks.expected()).isTrue();
        }
        assertThat(callbacks.expected()).isFalse();
        assertThat(callbacks.receive("GET", "code=c&state=s")).isEmpty();
    }

    // TODO-CASE another method, a broken query and a missing or wrong state are ignored and do not end the sign-in
    @Test
    void otherRequestsDoNotEndTheSignIn() throws Exception {
        try (LoopbackCallbacks.SignIn<String> signIn = callbacks.open("state", "context")) {
            assertThat(callbacks.receive("POST", "code=c&state=state")).contains(reply(LoopbackCallbacks.Kind.WRONG_METHOD, "context"));
            for (String query : new @Nullable String[] {null, "", "code=c", "code=c&state=stat", "code=c&state=state2", "error=e&state=other", "code=%zz&state=state"}) {
                assertThat(callbacks.receive("GET", query)).as("%s", query).contains(reply(LoopbackCallbacks.Kind.UNKNOWN, "context"));
            }
            assertThatThrownBy(() -> signIn.await(Duration.ZERO)).isInstanceOf(TimeoutException.class);

            assertThat(callbacks.receive("GET", "flag&=empty&code=good-code&state=state")).contains(reply(LoopbackCallbacks.Kind.DONE, "context"));
            assertThat(signIn.await(Duration.ZERO)).isEqualTo(new LoopbackCallbacks.Callback("good-code", "state", null));
        }
    }

    // TODO-CASE a redirect with the right state and an error, no code or a blank code fails the sign-in
    @Test
    void anErrorOrNoCodeFailsTheSignIn() throws Exception {
        for (String query : List.of("error=access_denied&state=s", "state=s", "code=&state=s", "code=%20+&state=s", "code=c&error=access_denied&state=s")) {
            try (LoopbackCallbacks.SignIn<String> signIn = callbacks.open("s", "context")) {
                assertThat(callbacks.receive("GET", query)).as(query).contains(reply(LoopbackCallbacks.Kind.FAILED, "context"));
                assertThat(signIn.await(Duration.ZERO).succeeded()).as(query).isFalse();
            }
        }
    }

    // TODO-CASE the first redirect decides a sign-in, and a later one is answered with that result and changes nothing
    @Test
    void theFirstRedirectDecides() throws Exception {
        try (LoopbackCallbacks.SignIn<String> signIn = callbacks.open("s", "context")) {
            callbacks.receive("GET", "code=first&state=s");

            assertThat(callbacks.receive("GET", "error=late&state=s")).contains(reply(LoopbackCallbacks.Kind.DONE, "context"));
            assertThat(signIn.await(Duration.ZERO).code()).isEqualTo("first");
        }
    }

    // TODO-CASE a redirect decides the sign-in of its state and no other one that waits
    @Test
    void eachStateHasItsOwnSignIn() throws Exception {
        try (LoopbackCallbacks.SignIn<String> first = callbacks.open("one", "first context");
                LoopbackCallbacks.SignIn<String> second = callbacks.open("two", "second context")) {
            assertThat(callbacks.receive("GET", "code=c&state=two")).contains(reply(LoopbackCallbacks.Kind.DONE, "second context"));

            assertThat(second.await(Duration.ZERO).code()).isEqualTo("c");
            assertThatThrownBy(() -> first.await(Duration.ZERO)).isInstanceOf(TimeoutException.class);
        }
    }

    // TODO-CASE parameters are decoded, a later name wins, and pairs without a name or an equals sign are left out
    @Test
    void parametersAreDecoded() {
        assertThat(LoopbackCallbacks.parameters("a=1&flag&=x&b=%26+%3D&a=2&c=")).isEqualTo(Map.of("a", "2", "b", "& =", "c", ""));
        assertThat(LoopbackCallbacks.parameters(null)).isEmpty();
        assertThatThrownBy(() -> LoopbackCallbacks.parameters("a=%4")).isInstanceOf(IllegalArgumentException.class);
        assertRefusesAChange(LoopbackCallbacks.parameters("a=1"));
    }

    private static void assertRefusesAChange(Map<String, String> parameters) {
        assertThatThrownBy(() -> parameters.put("b", "2")).isInstanceOf(UnsupportedOperationException.class);
    }

    // TODO-CASE the kinds of answer carry the statuses 405, 400, 200 and 400
    @Test
    void theStatusesAreFixed() {
        assertThat(LoopbackCallbacks.Kind.values()).extracting(LoopbackCallbacks.Kind::status).containsExactly(405, 400, 200, 400);
    }
}
