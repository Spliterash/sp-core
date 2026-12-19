plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Validation for sp-core inputs (Yavi)."

dependencies {
    api(project(":sp-core-core"))
    api(libs.yavi)
}
