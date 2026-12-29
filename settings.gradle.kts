pluginManagement {
    // The convention plugins of this build live in an included build, not buildSrc:
    // https://docs.gradle.org/current/userguide/sharing_build_logic_between_subprojects.html
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
    }
}

plugins {
    // A machine without JDK 25 gets one downloaded for the toolchain; a machine that has one never downloads.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

// Every project resolves from the same repositories, stated once:
// https://docs.gradle.org/current/userguide/best_practices_dependencies.html
// A mirror is configured per machine (an init script or a settings plugin in the Gradle user home), never here.
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
        // The Gradle plugins that commons-gradle applies (PIT, Sonar) are published to the Gradle Plugin Portal only; nothing else is taken from it.
        gradlePluginPortal {
            content {
                includeGroup("info.solidsoft.gradle.pitest")
                includeGroup("org.sonarsource.scanner.gradle")
            }
        }
    }
}

rootProject.name = "jaeseongs95-commons"

// Each shared module is one folder named commons-<area>. Add a module here and nowhere else.
include(
    "commons-base", "commons-files", "commons-crypto", "commons-process", "commons-json",
    "commons-database", "commons-migration", "commons-spring", "commons-server", "commons-test", "commons-gradle",
)

// Not published and no module: the builds that consume the published artifacts from a repository.
include("commons-e2e")
