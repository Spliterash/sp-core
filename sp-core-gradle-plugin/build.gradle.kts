import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    `java-gradle-plugin`
    id("spcore.kotlin-library")
    id("spcore.publish")
    alias(libs.plugins.plugin.publish)
}

description = "Gradle plugins of sp-core: module conventions with KSP and the application schema pipeline."

val repoUrl = providers.gradleProperty("spcore.repoUrl").orElse(spCoreProperties().getProperty("spcore.repoUrl"))

gradlePlugin {
    website = repoUrl
    vcsUrl = repoUrl.map { "$it.git" }
    plugins {
        create("spcoreModule") {
            id = "io.github.spliterash.spcore"
            implementationClass = "ru.spliterash.core.gradle.SpCoreModulePlugin"
            displayName = "sp-core module conventions"
            description = "Kotlin JVM (Java 21 bytecode), Spring and JPA compiler plugins, KSP2 with the sp-core processor."
            tags = listOf("kotlin", "ksp", "spring", "graphql")
        }
        create("spcoreApplication") {
            id = "io.github.spliterash.spcore.application"
            implementationClass = "ru.spliterash.core.gradle.SpCoreApplicationPlugin"
            displayName = "sp-core application"
            description = "Derives API errors from bytecode and assembles and verifies the GraphQL schema of an sp-core application."
            tags = listOf("kotlin", "graphql", "spring", "schema")
        }
    }
}

dependencies {
    implementation(libs.asm)
    implementation(libs.asm.tree)
    implementation(libs.asm.analysis)
    implementation(libs.graphql.java)
    implementation(libs.snakeyaml)
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.kotlin.allopen)
    implementation(libs.kotlin.noarg)
    implementation(libs.kotlin.metadata)
    implementation(libs.ksp.gradle.plugin)
    // Migration tasks run PostgreSQL and pg-schema-diff in Docker and apply migrations with Flyway.
    implementation(libs.tools.testcontainers.postgresql)
    implementation(libs.tools.flyway.core)
    implementation(libs.tools.flyway.postgresql)
    implementation(libs.tools.postgresql)

    testImplementation(libs.kctfork.core)
    testImplementation(gradleTestKit())
}

// SpCoreVersion.VALUE is the version of this very build, so the plugin always adds processor and annotations of its own version.
val generateSpCoreVersion = tasks.register("generateSpCoreVersion") {
    val out = layout.buildDirectory.dir("generated/spcore-version")
    val pluginVersion = project.version.toString()
    inputs.property("version", pluginVersion)
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile.resolve("ru/spliterash/core/gradle").apply { mkdirs() }
        dir.resolve("SpCoreVersion.kt").writeText(
            "package ru.spliterash.core.gradle\n\n/** Version of sp-core this plugin was built from. */\ninternal object SpCoreVersion {\n    const val VALUE: String = \"$pluginVersion\"\n}\n",
        )
    }
}
extensions.configure<KotlinJvmProjectExtension> { sourceSets.getByName("main").kotlin.srcDir(generateSpCoreVersion) }


// com.gradle.plugin-publish creates javadocJar late; Dokka replaces the empty Javadoc of a Kotlin project in it.
tasks.withType<Jar>().matching { it.name == "javadocJar" }.configureEach { from(tasks.named("dokkaGeneratePublicationHtml")) }

tasks.withType<Test>().configureEach {
    systemProperty("spcore.errorNamesCsv", rootDir.resolve("../sp-core-annotations/src/test/resources/error-names.csv").absolutePath)
    systemProperty("spcore.kspSrc", rootDir.resolve("../sp-core-ksp/src/main").absolutePath)
    systemProperty("spcore.kspVersion", libs.versions.ksp.get())
    systemProperty("spcore.annotationsSrc", rootDir.resolve("../sp-core-annotations/src/main/kotlin").absolutePath)
    systemProperty("spcore.sharedProperties", rootDir.resolve("../gradle.properties").absolutePath)
}
