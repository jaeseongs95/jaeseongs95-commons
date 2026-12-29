plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "Running operating system tools with deadlines and output limits, process trees, process identity and program lookup."

dependencies {
    api(project(":commons-base"))
    implementation(project(":commons-files"))
    implementation("org.slf4j:slf4j-api")
    testImplementation(project(":commons-test"))
    // ReleasedFolder waits with Spring's RetryTemplate.
    testImplementation("org.springframework:spring-core")
}
