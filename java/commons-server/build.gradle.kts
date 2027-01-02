// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Server security and transport building blocks: attempt limits, stateless challenges and tickets, JWT decoding, security headers, body limits, sign-in delays, loopback listening, CSRF rules, step-up re-authentication, passkey settings and OAuth sign-in parts."

dependencies {
    api(project(":commons-base"))
    implementation(project(":commons-http"))
    // The filter and the client types that are part of the API.
    api("org.springframework:spring-web")
    api("org.springframework.boot:spring-boot")
    api("org.springframework.boot:spring-boot-http-client")
    api("jakarta.validation:jakarta.validation-api")
    implementation("org.slf4j:slf4j-api")
    // Optional: an application declares what the classes it uses need (AccessTokens the jose module, server.oauth2 the OAuth client and Jackson,
    // SealedTickets Jackson, LoopbackListener the web server, BodyGuardFilter Tomcat for a form of undeclared length, BodyRefusals Spring MVC, DelayedSignInFilter Spring Security's web
    // module, server.oauth2 also its crypto module, its resource server for PlainBearerEntryPoint and its authorization server for NoRegisteredClients; server.csrf the web module,
    // FixedTokenAuthenticationProvider the resource server).
    compileOnly("org.springframework:spring-webmvc")
    compileOnly("org.springframework.security:spring-security-web")
    compileOnly("org.springframework.security:spring-security-crypto")
    compileOnly("org.springframework.security:spring-security-oauth2-resource-server")
    compileOnly("org.springframework.security:spring-security-oauth2-authorization-server")
    compileOnly("org.springframework.security:spring-security-oauth2-jose")
    compileOnly("org.springframework.security:spring-security-oauth2-client")
    compileOnly("org.springframework.boot:spring-boot-web-server")
    compileOnly("tools.jackson.core:jackson-databind")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    compileOnly("org.apache.tomcat.embed:tomcat-embed-core")
    testImplementation("org.springframework:spring-webmvc")
    testImplementation("org.springframework.security:spring-security-web")
    testImplementation("org.springframework.security:spring-security-crypto")
    testImplementation("org.springframework.security:spring-security-oauth2-jose")
    testImplementation("org.springframework.security:spring-security-oauth2-client")
    testImplementation("org.springframework.security:spring-security-oauth2-resource-server")
    testImplementation("org.springframework.security:spring-security-oauth2-authorization-server")
    testImplementation("org.springframework.boot:spring-boot-web-server")
    testImplementation("tools.jackson.core:jackson-databind")
    testImplementation("jakarta.servlet:jakarta.servlet-api")
    // The form decoding and the container it is compared with.
    testImplementation("org.apache.tomcat.embed:tomcat-embed-core")
    // A server started by Boot, for the address it listens on.
    testImplementation("org.springframework.boot:spring-boot-autoconfigure")
    testImplementation("org.springframework.boot:spring-boot-tomcat")
    testImplementation("org.springframework:spring-test")
    testImplementation(project(":commons-test"))
}
