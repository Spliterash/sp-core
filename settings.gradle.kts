pluginManagement {
    includeBuild("build-logic")
    includeBuild("sp-core-gradle-plugin")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("io.pfaulabs.kotachi") version "0.11.1"
}

kotachi {
    profile = "slop"
    exclude = listOf(":sp-core-example")
    rules {
        register("write-only-state") { enabled = true }
        register("fake-implementation") { enabled = true }
        register("single-impl-abstraction") { enabled = true }
        register("long-file") { enabled = true }
    }
}

rootProject.name = "sp-core"

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

// The plugin build is also a regular included build so that Dokka can aggregate it with the rest.
includeBuild("sp-core-gradle-plugin")

listOf(
    "sp-core-annotations", "sp-core-core", "sp-core-validation", "sp-core-security", "sp-core-graphql",
    "sp-core-state-machine", "sp-core-meta", "sp-core-templates", "sp-core-keycloak",
    "sp-core-persisted-queries", "sp-core-observability", "sp-core-ksp", "sp-core-test", "sp-core-example",
).forEach(::include)
