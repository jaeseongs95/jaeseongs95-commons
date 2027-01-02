// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.util.List;
import java.util.Set;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** The response of a problem detail that an exception handler answers with. Needs spring-web on the class path. */
public final class ProblemResponses {
    private ProblemResponses() {
    }

    /**
     * The response of a problem with the same status and body and, of its headers, only the allowed ones, such as {@code Allow} of a 405. Its {@code Content-Type} is
     * {@code application/problem+json}, so that a strict {@code Accept} header cannot turn the problem into a 406.
     *
     * @param <T> the type of the body
     * @param response the response as it was made
     * @param allowed the names of the headers to keep
     * @return the response of the problem
     */
    public static <T> ResponseEntity<T> keepHeaders(ResponseEntity<T> response, Set<String> allowed) {
        HttpHeaders kept = new HttpHeaders();
        for (String name : allowed) {
            List<String> values = response.getHeaders().getOrEmpty(name);
            if (!values.isEmpty()) {
                kept.addAll(name, values);
            }
        }
        kept.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return new ResponseEntity<>(response.getBody(), kept, response.getStatusCode());
    }
}
