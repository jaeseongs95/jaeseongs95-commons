// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Installing a service on Windows and Linux: service definitions, managed files, backups, AOT training and health checks."

dependencies {
    implementation(project(":commons-base"))
    api(project(":commons-files"))
    // ServiceCommands and AotStart take a ToolRunner in their signatures.
    api(project(":commons-process"))
    implementation(project(":commons-http"))
    // ReadinessPolling takes a BackOff of Spring in its signature.
    api("org.springframework:spring-core")
    implementation("tools.jackson.core:jackson-core")
    api(project(":commons-secure-files"))
    testImplementation(project(":commons-test"))
    testImplementation("org.mockito:mockito-core")
}

tasks.withType<Test>().configureEach {
    // The pinned folders of Windows call the system through JNA; a program that uses this module allows it the same way.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
