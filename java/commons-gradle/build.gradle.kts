// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    // Applied first: the library conventions then leave the publications to it (the plugin jar and one marker per plugin id).
    `java-gradle-plugin`
    id("io.github.jaeseongs95.commons.library")
}

repositories {
    gradlePluginPortal {
        content {
            includeGroup("info.solidsoft.gradle.pitest")
        }
    }
}

description = "General-purpose Gradle plugins: Java conventions, coverage of a module and of the whole build, test suites, the settings of test JVMs, test isolation, a machine-wide heap ledger, mutation testing, checks of compiler warnings, managed versions, third-party notices, trust rules and run time class paths, test time summaries, jar signing, database test lanes and scripts assembled from fragments."

gradlePlugin {
    // Each plugin is registered here with the id io.github.jaeseongs95.commons.<name>.
    plugins {
        register("javaConventions") {
            id = "io.github.jaeseongs95.commons.java-conventions"
            implementationClass = "io.github.jaeseongs95.commons.gradle.JavaConventionsPlugin"
        }
        register("testConventions") {
            id = "io.github.jaeseongs95.commons.test-conventions"
            implementationClass = "io.github.jaeseongs95.commons.gradle.TestConventionsPlugin"
        }
        register("testIsolation") {
            id = "io.github.jaeseongs95.commons.test-isolation"
            implementationClass = "io.github.jaeseongs95.commons.gradle.TestIsolationPlugin"
        }
        register("compilerChecks") {
            id = "io.github.jaeseongs95.commons.compiler-checks"
            implementationClass = "io.github.jaeseongs95.commons.gradle.CompilerChecksPlugin"
        }
        register("coverage") {
            id = "io.github.jaeseongs95.commons.coverage"
            implementationClass = "io.github.jaeseongs95.commons.gradle.CoveragePlugin"
        }
        register("coverageAggregate") {
            id = "io.github.jaeseongs95.commons.coverage-aggregate"
            implementationClass = "io.github.jaeseongs95.commons.gradle.CoverageAggregatePlugin"
        }
        register("testTimeSummary") {
            id = "io.github.jaeseongs95.commons.test-time-summary"
            implementationClass = "io.github.jaeseongs95.commons.gradle.TestTimeSummaryPlugin"
        }
        register("thirdPartyNotices") {
            id = "io.github.jaeseongs95.commons.third-party-notices"
            implementationClass = "io.github.jaeseongs95.commons.gradle.ThirdPartyNoticesPlugin"
        }
        register("trustedArtifacts") {
            id = "io.github.jaeseongs95.commons.trusted-artifacts"
            implementationClass = "io.github.jaeseongs95.commons.gradle.TrustedArtifactsPlugin"
        }
        register("runtimeClasspath") {
            id = "io.github.jaeseongs95.commons.runtime-classpath"
            implementationClass = "io.github.jaeseongs95.commons.gradle.RuntimeClasspathPlugin"
        }
        register("heapLedger") {
            id = "io.github.jaeseongs95.commons.heap-ledger"
            implementationClass = "io.github.jaeseongs95.commons.gradle.HeapLedgerPlugin"
        }
        register("heapLedgerGuard") {
            id = "io.github.jaeseongs95.commons.heap-ledger-guard"
            implementationClass = "io.github.jaeseongs95.commons.gradle.HeapLedgerGuardPlugin"
        }
        register("databaseTests") {
            id = "io.github.jaeseongs95.commons.database-tests"
            implementationClass = "io.github.jaeseongs95.commons.gradle.DatabaseTestsPlugin"
        }
        register("requestedPoms") {
            id = "io.github.jaeseongs95.commons.requested-poms"
            implementationClass = "io.github.jaeseongs95.commons.gradle.RequestedPomsPlugin"
        }
        register("scriptAssembly") {
            id = "io.github.jaeseongs95.commons.script-assembly"
            implementationClass = "io.github.jaeseongs95.commons.gradle.ScriptAssemblyPlugin"
        }
        register("mutationTesting") {
            id = "io.github.jaeseongs95.commons.mutation-testing"
            implementationClass = "io.github.jaeseongs95.commons.gradle.MutationTestingPlugin"
        }
    }
}

dependencies {
    // The rule of device names (FileNames) is that of the files module; build-logic compiles the same source.
    implementation(project(":commons-files"))
    // The one reader of XML (XmlReaders) is that of the base module; build-logic compiles the same source.
    implementation(project(":commons-base"))
    // Only mutation-testing needs the PIT plugin, and only in a build that asks for a mutation run: that build brings it.
    compileOnly(libs.pitest.plugin)
    testImplementation(libs.pitest.plugin)
    // The builds that the tests of the plugins run.
    testImplementation(gradleTestKit())
    testImplementation(project(":commons-test"))
}

// TestKit puts the runtime class path of the plugins on the class path of the builds it runs, which the compile only PIT plugin is not part of
// (https://docs.gradle.org/current/userguide/test_kit.html#sub:test-kit-classpath-injection).
val pluginUnderTestOnly = configurations.register("pluginUnderTestOnly") {
    isCanBeResolved = true
    isCanBeConsumed = false
}
dependencies {
    add(pluginUnderTestOnly.name, libs.pitest.plugin)
}
tasks.pluginUnderTestMetadata {
    pluginClasspath.from(pluginUnderTestOnly)
}

// The builds that the tests run with TestKit are JVMs of their own, which the agent of the test JVM does not reach: GradleFixture gives them the same JaCoCo agent, and what they write
// is one more file of execution data beside test.exec (https://docs.gradle.org/current/userguide/test_kit.html, https://www.jacoco.org/jacoco/trunk/doc/agent.html).
val testKitAgent = configurations.register("testKitAgent") {
    isCanBeResolved = false
    isCanBeConsumed = false
}
val testKitAgentJar = configurations.register("testKitAgentJar") {
    isCanBeResolved = true
    isCanBeConsumed = false
    extendsFrom(testKitAgent.get())
}
dependencies {
    add(testKitAgent.name, "org.jacoco:org.jacoco.agent:${libs.versions.jacoco.get()}:runtime")
}

tasks.test {
    // ProjectBuilder defines classes in a class loader, which needs java.lang open on this JDK.
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")

    val agent: FileCollection = files(testKitAgentJar)
    val data = layout.buildDirectory.file("jacoco/testKit.exec")
    val projectBuilderHome = layout.buildDirectory.dir("tmp/project-builder-home")
    inputs.files(agent).withPropertyName("testKitAgent").withNormalizer(ClasspathNormalizer::class)
    outputs.file(data).withPropertyName("testKitExecutionData")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Dcommons.testkit.agent=${agent.singleFile.absolutePath}",
            "-Dcommons.testkit.executionData=${data.get().asFile.absolutePath}",
            "-Dcommons.test.projectBuilderUserHome=${projectBuilderHome.get().asFile.absolutePath}",
        )
    })
    // The daemons append to the file, so what an earlier run wrote (of classes that may have changed since) is removed first.
    doFirst {
        data.get().asFile.delete()
    }
}
