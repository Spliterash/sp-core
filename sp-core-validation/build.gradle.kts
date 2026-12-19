plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Validation for sp-core inputs: Rules on Yavi with paths from the generated metamodel."

dependencies {
    api(project(":sp-core-annotations"))
    api(project(":sp-core-core"))
    api(libs.yavi)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
