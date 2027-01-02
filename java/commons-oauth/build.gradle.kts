// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "OAuth and OpenID Connect outside a servlet container: a sign-in with PKCE, a token cache, remote keys and the verification of tokens from outside."

dependencies {
    // Types of these stand in public signatures: the callbacks of a sign-in, the folder of the token cache and its mapper.
    api(project(":commons-base"))
    api(project(":commons-http"))
    api(project(":commons-secure-files"))
    api("tools.jackson.core:jackson-databind")
    implementation(project(":commons-json"))
    implementation(project(":commons-crypto"))
    implementation("org.springframework:spring-web")
    implementation("org.springframework.security:spring-security-oauth2-client")
    // brings the JOSE library (Nimbus) in the release that Spring Security is built with
    implementation("org.springframework.security:spring-security-oauth2-jose")
    // commons-http leaves it to the consumer of PinnedHttpGet
    implementation("org.apache.httpcomponents.client5:httpclient5")
    testImplementation(project(":commons-test"))
}

tasks.withType<Test>().configureEach {
    // the folder of the token cache is checked through JNA
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
