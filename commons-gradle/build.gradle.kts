plugins {
    // Applied first: the library conventions then leave the publications to it (the plugin jar and one marker per plugin id).
    `java-gradle-plugin`
    id("io.github.jaeseongs95.commons.library")
}

description = "General-purpose Gradle plugins: Java conventions, coverage, test suites, a machine-wide heap ledger, mutation testing, compiler warning and managed version checks, jar signing and database test lanes."

gradlePlugin {
    // Each plugin is registered here with the id io.github.jaeseongs95.commons.<name>.
    plugins {
        register("javaConventions") {
            id = "io.github.jaeseongs95.commons.java-conventions"
            implementationClass = "io.github.jaeseongs95.commons.gradle.JavaConventionsPlugin"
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
            implementationClass = "io.github.jaeseongs95.commons.gradle.BusinessDbPlugin"
        }
        register("requestedPoms") {
            id = "io.github.jaeseongs95.commons.requested-poms"
            implementationClass = "io.github.jaeseongs95.commons.gradle.RequestedPomsPlugin"
        }
        register("sonarWiring") {
            id = "io.github.jaeseongs95.commons.sonar-wiring"
            implementationClass = "io.github.jaeseongs95.commons.gradle.SonarWiringPlugin"
        }
        register("mutationTesting") {
            id = "io.github.jaeseongs95.commons.mutation-testing"
            implementationClass = "io.github.jaeseongs95.commons.gradle.MutationTestingPlugin"
        }
    }
}

dependencies {
    implementation(libs.pitest.plugin)
    implementation(libs.sonarqube.plugin)
    implementation(libs.sonar.plugin.api) { isTransitive = false }
    // The builds that the tests of the plugins run.
    testImplementation(gradleTestKit())
    testImplementation(project(":commons-test"))
}

// The builds that the tests run with TestKit are JVMs of their own, which the agent of the test JVM does not reach: GradleFixture gives them the same JaCoCo agent, and what they write
// is one more file of execution data beside test.exec (https://docs.gradle.org/current/userguide/test_kit.html, https://www.jacoco.org/jacoco/trunk/doc/agent.html).
val testKitAgent = configurations.dependencyScope("testKitAgent")
val testKitAgentJar = configurations.resolvable("testKitAgentJar") {
    extendsFrom(testKitAgent.get())
}
dependencies {
    testKitAgent("org.jacoco:org.jacoco.agent:${libs.versions.jacoco.get()}:runtime")
}

tasks.test {
    // ProjectBuilder defines classes in a class loader, which needs java.lang open on this JDK.
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")

    val agent: FileCollection = files(testKitAgentJar)
    val data = layout.buildDirectory.file("jacoco/testKit.exec")
    inputs.files(agent).withPropertyName("testKitAgent").withNormalizer(ClasspathNormalizer::class)
    outputs.file(data).withPropertyName("testKitExecutionData")
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dcommons.testkit.agent=${agent.singleFile.absolutePath}", "-Dcommons.testkit.executionData=${data.get().asFile.absolutePath}")
    })
    // The daemons append to the file, so what an earlier run wrote (of classes that may have changed since) is removed first.
    doFirst {
        data.get().asFile.delete()
    }
}
