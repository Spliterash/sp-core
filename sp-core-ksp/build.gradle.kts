plugins {
    id("spcore.kotlin-library")
    id("spcore.publish")
}

description = "KSP2 processor of sp-core: step 1 of the build pipeline."

dependencies {
    implementation(project(":sp-core-annotations"))
    implementation(libs.ksp.api)
    implementation(libs.kotlinpoet)
    implementation(libs.kotlinpoet.ksp)
    testImplementation(libs.kctfork.ksp)
}
