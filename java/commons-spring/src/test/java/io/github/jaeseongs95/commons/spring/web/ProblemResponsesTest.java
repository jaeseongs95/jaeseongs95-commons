// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ProblemResponsesTest {

    // TODO-CASE Only the allowed headers stay, the response is a problem, and its status and body are the same.
    @Test
    void onlyTheAllowedHeadersStay() {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.METHOD_NOT_ALLOWED);
        ResponseEntity<Object> made = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header("Allow", "GET").header("Retry-After", "1")
                .contentType(MediaType.TEXT_HTML).body(problem);

        ResponseEntity<Object> kept = ProblemResponses.keepHeaders(made, Set.of("allow", "Accept"));

        assertThat(kept.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(kept.getBody()).isSameAs(problem);
        assertThat(kept.getHeaders().getOrEmpty("Allow")).containsExactly("GET");
        assertThat(kept.getHeaders().getOrEmpty("Retry-After")).isEmpty();
        assertThat(kept.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(kept.getHeaders().headerNames()).hasSize(2);
    }
}
