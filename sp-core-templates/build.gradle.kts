plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "Templated entities and instances for sp-core."

dependencies {
    api(project(":sp-core-core"))
    api(project(":sp-core-validation"))
    api(project(":sp-core-meta"))
    api(project(":sp-core-graphql"))
}
