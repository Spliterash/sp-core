plugins {
    id("spcore.kotlin-library")
    id("spcore.publish")
}

description = "Annotations and base error contracts of sp-core (no Spring, no Hibernate)."

kotlin { explicitApi() }

dokka {
    dokkaSourceSets.configureEach {
        reportUndocumented = true
    }
    dokkaPublications.configureEach { failOnWarning = true }
}

dependencies {
    testImplementation(libs.kctfork.core)
    testImplementation(libs.asm)
}
