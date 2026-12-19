plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Runtime foundation of sp-core: Spring Boot, Hibernate, Jackson 3, Flyway, db-scheduler."

dependencies {
    api(project(":sp-core-annotations"))
    api(libs.spring.boot.starter.data.jpa)
    api(libs.spring.boot.starter.jackson)
    api(libs.hibernate.envers)
    api(libs.flyway.core)
    api(libs.flyway.postgresql)
    api(libs.db.scheduler)
    api(libs.jackson.module.kotlin)
    runtimeOnly(libs.postgresql)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit)
    // Jackson 2 must not be able to hijack Hibernate JSON mapping.
    testRuntimeOnly(libs.jackson2.databind)
}
