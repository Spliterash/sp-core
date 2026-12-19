plugins {
    id("spcore.spring-library")
    id("spcore.publish")
}

description = "State machines for sp-core entities."

dependencies {
    api(project(":sp-core-core"))
}
