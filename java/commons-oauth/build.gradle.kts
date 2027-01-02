// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "OAuth and OpenID Connect outside a servlet container: a sign-in with PKCE, a token cache, remote keys and the verification of tokens from outside."

dependencies {
    implementation(project(":commons-base"))
    implementation(project(":commons-http"))
    implementation(project(":commons-json"))
    testImplementation(project(":commons-test"))
}
