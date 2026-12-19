plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Test support for sp-core applications (Testcontainers, Spring Boot Test)."

dependencies {
    api(project(":sp-core-core"))
    api(project(":sp-core-graphql"))
    api(project(":sp-core-security"))
    api(libs.spring.boot.starter.test)
    api(libs.testcontainers.postgresql)
    api(libs.spring.boot.starter.oauth2.resource.server)
}
