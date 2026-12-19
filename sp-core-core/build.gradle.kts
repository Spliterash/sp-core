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
    api(libs.spring.boot.starter.flyway)
    api(libs.flyway.postgresql)
    api(libs.db.scheduler)
    api(libs.micrometer.core)
    api(libs.reactor.core)
    api(libs.jackson.module.kotlin)
    runtimeOnly(libs.postgresql)
    // Redis transport of events: present only when the application uses `sp-core.events.transport=redis`.
    compileOnly(libs.spring.boot.starter.data.redis)

    testImplementation(project(":sp-core-test"))
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.data.redis)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit)
    // Jackson 2 must not be able to hijack Hibernate JSON mapping.
    testRuntimeOnly(libs.jackson2.databind)
}
