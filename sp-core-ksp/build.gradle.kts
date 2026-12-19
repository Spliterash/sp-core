plugins {
    id("spcore.kotlin-library")
    id("spcore.publish")
}

description = "KSP2 processor of sp-core: step 1 of the build pipeline."

dependencies {
    implementation(project(":sp-core-annotations"))
    implementation(libs.ksp.api)
    testImplementation(libs.kctfork.ksp)
    testImplementation(project(":sp-core-core"))
    testImplementation(project(":sp-core-graphql"))
    testImplementation(project(":sp-core-state-machine"))
    testImplementation(project(":sp-core-meta"))
    testImplementation(project(":sp-core-templates"))
}
