plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "GraphQL layer of sp-core on Spring for GraphQL."

dependencies {
    api(project(":sp-core-core"))
    api(project(":sp-core-validation"))
    api(project(":sp-core-security"))
    api(libs.spring.boot.starter.graphql)
    api(libs.spring.boot.starter.websocket)

    testImplementation(libs.spring.boot.starter.test)
}
