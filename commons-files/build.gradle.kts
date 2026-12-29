plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Operating-system-neutral file handling: atomic publication, owner-only files, portable paths, case and normalization probes, locks and sorted walks."

dependencies {
    // FileLocks reports a lock held by this JVM through SLF4J (version from the Spring Boot BOM).
    implementation("org.slf4j:slf4j-api")
    testImplementation(project(":commons-test"))
    testImplementation("org.mockito:mockito-core")
}
