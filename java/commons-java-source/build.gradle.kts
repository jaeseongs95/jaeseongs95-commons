// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Reading Java source without compiling it: tokens, declarations and the tests in a source file."

dependencies {
    // The parity test runs compiled samples with the launcher of JUnit.
    testImplementation("org.junit.platform:junit-platform-launcher")
}
