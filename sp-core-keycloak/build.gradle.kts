plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Keycloak integration for sp-core: JWT resource server, WebSocket authentication and the Admin API client."

dependencies {
    api(project(":sp-core-security"))
    implementation(libs.retrofit)
    implementation(libs.spring.boot.starter.jackson)
    implementation(libs.jackson.module.kotlin)
    compileOnly(libs.spring.boot.starter.webmvc)
    compileOnly(libs.spring.boot.starter.websocket)
    compileOnly(libs.spring.boot.starter.graphql)
    compileOnly(libs.context.propagation)

    testImplementation(project(":sp-core-test"))
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.webmvc)
    testImplementation(libs.spring.boot.starter.websocket)
    testImplementation(libs.spring.boot.starter.graphql)
    testImplementation(libs.wiremock)
}
