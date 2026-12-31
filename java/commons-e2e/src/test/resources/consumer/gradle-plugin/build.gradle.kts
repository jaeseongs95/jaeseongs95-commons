// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    `java-library`
    // The version is stated in the settings (pluginManagement).
    id("io.github.jaeseongs95.commons.requested-poms")
    id("io.github.jaeseongs95.commons.database-tests")
}

// Verify databaseTests extension and databaseTest task are registered cleanly.
tasks.register("verifyDatabaseTestsPlugin") {
    val hasTask = tasks.names.contains("databaseTest")
    val hasExtension = project.extensions.findByName("databaseTests") != null
    doLast {
        check(hasTask) { "Expected databaseTest task" }
        check(hasExtension) { "Expected databaseTests extension" }
    }
}
tasks.named("check") {
    dependsOn("verifyDatabaseTestsPlugin")
}
