plugins {
    `java-gradle-plugin`
}

group = "io.github.jaeseongs95.commons"

gradlePlugin {
    plugins {
        // Every shared module applies this one plugin and states only its own dependencies.
        register("commonsLibrary") {
            id = "io.github.jaeseongs95.commons.library"
            implementationClass = "io.github.jaeseongs95.commons.build.CommonsLibraryPlugin"
        }
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}
