plugins {
    // Both plugins are requested here so Gradle loads them (and the Kotlin plugin they share) once for every subproject.
    id("spcore.kotlin-library") apply false
    id("io.github.spliterash.spcore") apply false
    id("spcore.docs")
}

dependencies {
    dokka(project(":sp-core-annotations"))
    dokka(project(":sp-core-core"))
    dokka(project(":sp-core-validation"))
    dokka(project(":sp-core-security"))
    dokka(project(":sp-core-graphql"))
    dokka(project(":sp-core-state-machine"))
    dokka(project(":sp-core-meta"))
    dokka(project(":sp-core-templates"))
    dokka(project(":sp-core-keycloak"))
    dokka(project(":sp-core-persisted-queries"))
    dokka(project(":sp-core-observability"))
    dokka(project(":sp-core-ksp"))
    dokka(project(":sp-core-test"))
    dokka("io.github.spliterash.spcore:sp-core-gradle-plugin")
}
