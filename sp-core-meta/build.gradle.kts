plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Typed meta properties for sp-core entities."

dependencies {
    api(project(":sp-core-core"))
    api(project(":sp-core-graphql"))
}
