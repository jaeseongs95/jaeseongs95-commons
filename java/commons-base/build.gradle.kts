// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "JDK-only types every module shares: secrets, digests, random and canonical JSON text, time and versions, frozen values and patches, text and line rules, closed sets, cursors and pages, framed lists and fingerprints, unique codes of names, values kept by revision, reordering, batches and calendar ranges, addresses, heap budgets, deprecations and safe failure summaries."

dependencies {
    // The annotations on SecretValue are read only by an application that has Jackson, which brings them at run time.
    compileOnlyApi("com.fasterxml.jackson.core:jackson-annotations")
    // The constraints of the validation package are read only by an application that has a validator, which brings the API at run time.
    compileOnlyApi("jakarta.validation:jakarta.validation-api")
    testImplementation("ch.qos.logback:logback-classic")
    testImplementation(project(":commons-test"))
    // The constraints are run by a validator in their tests; version from the Boot BOM.
    testImplementation("org.springframework.boot:spring-boot-starter-validation")
}
