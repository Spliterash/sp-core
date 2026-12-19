plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Keycloak integration for sp-core."

dependencies {
    api(project(":sp-core-security"))
}
