// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

// Resolves every published module on its own, as the run time class path of a consumer, and prints what each one brings.
plugins {
    java
}

val commonsVersion = providers.gradleProperty("commonsVersion").get()
val modules = providers.gradleProperty("commonsModules").get().split(",")

// A consumer that reads only the POMs, as Maven does. Repositories of a project take the place of those of the settings.
if (providers.gradleProperty("fromPom").isPresent) {
    repositories {
        maven {
            url = uri(providers.gradleProperty("commonsRepository").get())
            metadataSources {
                mavenPom()
                ignoreGradleMetadataRedirection()
            }
        }
        mavenCentral()
    }
}

val brought = modules.associateWith { module ->
    val classpath = configurations.detachedConfiguration(dependencies.create("io.github.jaeseongs95.commons:$module:$commonsVersion"))
    classpath.attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category::class.java, Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements::class.java, LibraryElements.JAR))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling::class.java, Bundling.EXTERNAL))
    }
    classpath.incoming.artifacts.resolvedArtifacts.map { artifacts -> artifacts.map { it.id.componentIdentifier.displayName }.sorted() }
}

tasks.register("printDependencies") {
    val dependenciesByModule = brought
    doLast {
        dependenciesByModule.forEach { (module, components) -> components.get().forEach { println("e2e.dependency=$module $it") } }
    }
}
