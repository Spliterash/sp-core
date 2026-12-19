plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Apollo persisted queries for sp-core GraphQL."

dependencies {
    api(project(":sp-core-core"))
    api(project(":sp-core-graphql"))
    api(project(":sp-core-security"))

    testImplementation(project(":sp-core-test"))
    testImplementation(libs.spring.boot.starter.test)
}
