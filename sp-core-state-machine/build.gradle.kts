plugins {
    id("spcore.spring-library")
    // The journal entity is part of the API (`StateTransition`), so the module carries an sp-core index like an application module does.
    id("spcore.example")
    id("io.github.spliterash.spcore")
    id("spcore.publish")
}

description = "State machines for sp-core entities."

dependencies {
    api(project(":sp-core-core"))
    api(project(":sp-core-graphql"))

    testImplementation(project(":sp-core-test"))
    testImplementation(libs.spring.boot.starter.test)
}
