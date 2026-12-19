plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Permission model and Spring Security integration for sp-core."

dependencies {
    api(project(":sp-core-core"))
    api(libs.spring.boot.starter.security)
    api(libs.spring.boot.starter.oauth2.resource.server)
}
