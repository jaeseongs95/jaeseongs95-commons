// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Reading test reports: JUnit XML, coverage from JaCoCo, Cobertura and lcov, the results of one case merged, and bounded gzip, with limits that the caller gives."

dependencies {
    // An outcome is a Token of base, so consumers see base.
    api(project(":commons-base"))
    // The constraints on the results are read only by an application that has a validator, which brings the API at run time.
    compileOnlyApi("jakarta.validation:jakarta.validation-api")
    testImplementation(project(":commons-test"))
    // The constraints are run by a validator in their tests; version from the Boot BOM.
    testImplementation("org.springframework.boot:spring-boot-starter-validation")
}
