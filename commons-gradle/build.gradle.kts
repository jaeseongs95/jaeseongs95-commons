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

tasks.test {
    // ProjectBuilder defines classes in a class loader, which needs java.lang open on this JDK.
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
}
