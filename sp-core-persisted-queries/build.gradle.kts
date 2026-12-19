plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Apollo persisted queries for sp-core GraphQL."

dependencies {
    api(project(":sp-core-graphql"))
}
