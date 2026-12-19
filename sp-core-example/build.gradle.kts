plugins {
    id("spcore.example")
    alias(libs.plugins.spring.boot)
    id("io.github.spliterash.spcore.application")
}

description = "End-to-end example of the sp-core build pipeline. Not published."

// The example is a plain consumer: Kotlin, KSP and the processor come from the sp-core plugin, versions from the Boot BOM.
dependencies {
    implementation(project(":sp-core-core"))
    implementation(project(":sp-core-validation"))
    implementation(project(":sp-core-security"))
    implementation(project(":sp-core-graphql"))
    implementation(project(":sp-core-state-machine"))
    implementation(project(":sp-core-meta"))
    implementation(project(":sp-core-templates"))
    implementation(project(":sp-core-keycloak"))
    implementation(project(":sp-core-persisted-queries"))
    implementation(project(":sp-core-observability"))
    implementation("org.springframework.boot:spring-boot-starter-graphql")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    // bootRun starts the PostgreSQL of compose.yaml; the jar and the tests do not need it.
    developmentOnly(platform(libs.spring.boot.bom))
    developmentOnly(libs.spring.boot.docker.compose)

    testImplementation(project(":sp-core-test"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

spCore { migrations { basePackages.addAll("ru.spliterash.core.example", "ru.spliterash.core.statemachine", "ru.spliterash.core.templates") } }

abstract class BootJarArgument : CommandLineArgumentProvider {
    @get:Input
    abstract val path: Property<String>

    override fun asArguments() = listOf("-Dspcore.bootJar=${path.get()}")
}

tasks.withType<Test> {
    useJUnitPlatform()
    // The fat jar is started by BootJarTest: the manifest and the schema must load from BOOT-INF/classes, not only from a plain classpath.
    dependsOn(tasks.bootJar)
    jvmArgumentProviders += objects.newInstance<BootJarArgument>().also { it.path.set(tasks.bootJar.flatMap { jar -> jar.archiveFile }.map { f -> f.asFile.path }) }
}
