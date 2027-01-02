// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A small application with pages, a one-time token form and the passkey endpoints; it keeps the JSON it was posted. */
@RestController
class SignInSite {

    final boolean passkeys;
    final List<String> posted = new CopyOnWriteArrayList<>();

    SignInSite(boolean passkeys) {
        this.passkeys = passkeys;
    }

    @GetMapping(value = {"/login", "/enrol"}, produces = "text/html")
    String page() {
        return Documents.withCsrf("page", "token-1");
    }

    @PostMapping("/login/ott")
    ResponseEntity<String> oneTimeToken(@RequestParam("token") String token, @RequestParam("_csrf") String csrf) {
        return ResponseEntity.status("good".equals(token) && "token-1".equals(csrf) ? HttpStatus.FOUND : HttpStatus.FORBIDDEN).build();
    }

    @GetMapping("/who")
    String who(HttpServletRequest request) {
        Object context = request.getSession().getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        return request.getRemoteAddr() + " " + (context instanceof SecurityContext signedIn ? Objects.requireNonNull(signedIn.getAuthentication(), "authentication").getName() : "nobody");
    }

    @GetMapping("/probe")
    ResponseEntity<String> probe() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }

    @PostMapping({"/webauthn/register/options", "/webauthn/authenticate/options"})
    ResponseEntity<String> options(@RequestHeader("X-CSRF-TOKEN") String csrf) {
        return passkeys && "token-1".equals(csrf) ? ResponseEntity.ok("{\"challenge\":\"c2FsdA\"}") : ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    @PostMapping("/webauthn/register")
    ResponseEntity<String> register(@RequestBody String body) {
        posted.add(body);
        return ResponseEntity.ok("{\"success\":true}");
    }

    @PostMapping("/login/webauthn")
    ResponseEntity<String> signIn(@RequestBody String body) {
        posted.add(body);
        return passkeys ? ResponseEntity.ok("{\"authenticated\":" + body.contains("\"credType\":\"public-key\"") + "}")
                : ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }
}
