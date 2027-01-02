// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "A frame for command line programs: commands, options, messages and exit codes."

dependencies {
    api(project(":commons-base"))
    api(project(":commons-files"))
    // the runner, the failure report and the logging of a program built on this module
    api("org.springframework.boot:spring-boot-starter")
    // The command and its registry. No BOM of the build manages Spring Shell. The two excluded serve annotated commands, which this module has none of.
    api("org.springframework.shell:spring-shell-core:4.0.4") {
        exclude(group = "org.glassfish", module = "jakarta.el")
        exclude(group = "org.hibernate.validator", module = "hibernate-validator")
    }
    testImplementation(project(":commons-test"))
}
