plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "History-based migration of SQL scripts, translated to the dialect of the connected database product."

dependencies {
    api(project(":commons-database"))
    implementation(project(":commons-base"))
    implementation(project(":commons-crypto"))
    implementation("org.slf4j:slf4j-api")
    testImplementation("com.h2database:h2")
    testImplementation(project(":commons-test"))
}
