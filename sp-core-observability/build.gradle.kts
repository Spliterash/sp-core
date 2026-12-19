plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Metrics, tracing and logs of sp-core applications."

dependencies {
    api(project(":sp-core-core"))
    api(project(":sp-core-graphql"))
    api(libs.spring.boot.starter.actuator)
    api(libs.micrometer.registry.prometheus)
    api(libs.spring.boot.starter.opentelemetry)
    api(libs.hibernate.micrometer)
    compileOnly(libs.spring.boot.starter.webmvc)

    testImplementation(libs.spring.boot.starter.test)
}
