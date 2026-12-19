import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    `java-library`
    id("org.jetbrains.dokka")
}

val shared = spCoreProperties()
group = shared.getProperty("group")
version = shared.getProperty("version")

// Module.md is the module description page; it also makes modules without code yet appear in the API reference.
dokka {
    dokkaSourceSets.configureEach {
        if (file("Module.md").isFile) includes.from("Module.md")
    }
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

// JDK 25 on the host, Java 21 bytecode and API checked against Java 21: no toolchain, no Foojay.
tasks.withType<JavaCompile>().configureEach { options.release = 21 }
kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
        freeCompilerArgs.addAll("-Xjdk-release=21", "-Xannotation-default-target=param-property")
    }
}

// Spring Boot BOM and test libraries manage newer Kotlin/KSP than the toolchain of this repository.
val kotlinVersion = libs.findVersion("kotlin").get().requiredVersion
val kspVersion = libs.findVersion("ksp").get().requiredVersion
configurations.configureEach {
    resolutionStrategy.eachDependency {
        when {
            requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-") -> useVersion(kotlinVersion)
            requested.group == "com.google.devtools.ksp" -> useVersion(kspVersion)
        }
    }
}

dependencies {
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("spcore.postgres.image", libs.findVersion("postgres-image").get().requiredVersion)
    // Tests (kctfork, Testcontainers, Spring contexts) need more than the default heap.
    maxHeapSize = "2g"
}
