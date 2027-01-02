// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

plugins {
    id("io.github.jaeseongs95.commons.library")
}

description = "SQL dialects of seven database products on Spring Data JDBC, statement assembly, connection setup, transactions, error translation and encrypted columns."

dependencies {
    api(project(":commons-base"))
    api(project(":commons-crypto"))
    api("org.springframework:spring-jdbc")
    api("org.springframework:spring-tx")
    api("org.springframework:spring-context")
    api("org.springframework.data:spring-data-jdbc")
    api("jakarta.validation:jakarta.validation-api")
    api("com.zaxxer:HikariCP")
    implementation("org.springframework.boot:spring-boot-jdbc")
    // DatabaseTransactionSupport exposes TransactionManagerCustomizers in its public signature.
    api("org.springframework.boot:spring-boot-transaction")
    // JsonRecords takes the application's JsonMapper in its public constructor.
    api("tools.jackson.core:jackson-databind")
    runtimeOnly("com.fasterxml.jackson.core:jackson-annotations")
    implementation("org.slf4j:slf4j-api")
    testImplementation("com.h2database:h2")
    testImplementation("org.springframework:spring-test")
    testImplementation("org.mockito:mockito-core")
    // Utf8SizeTest needs a validator behind the validation API.
    testImplementation("org.springframework.boot:spring-boot-starter-validation")
    testImplementation(project(":commons-test"))
    testImplementation(project(":commons-test-database"))
}
