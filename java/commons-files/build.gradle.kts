// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Operating-system-neutral file handling: atomic publication, owner-only files, removal that follows no link, portable paths and globs, case and normalization probes, locks, sorted walks, checksum lists, the quarantine of stored files that no row uses, JAR manifest versions and plain path forms."

dependencies {
    testImplementation(project(":commons-test"))
    testImplementation("org.mockito:mockito-core")
    testImplementation(libs.jimfs)
    testImplementation(libs.guava) { because("CVE-2026-102554: jimfs 1.3.2 asks for 33.7.1-jre") }
}
