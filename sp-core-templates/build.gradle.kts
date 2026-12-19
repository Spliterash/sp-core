plugins {
    id("spcore.spring-library")
    // TemplateConflict is an error of the API, so the module carries an sp-core index like an application module does.
    id("spcore.example")
    id("io.github.spliterash.spcore")
    id("spcore.publish")
}

description = "Templated entities and instances for sp-core."

dependencies {
    api(project(":sp-core-core"))
    api(project(":sp-core-validation"))
    api(project(":sp-core-meta"))
    api(project(":sp-core-graphql"))
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    testImplementation(libs.spring.boot.starter.test)
}
