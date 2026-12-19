package ru.spliterash.core.gradle

import com.google.devtools.ksp.gradle.KspExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.compile.JavaCompile
import org.jetbrains.kotlin.allopen.gradle.AllOpenExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/** `io.github.spliterash.spcore`: Kotlin JVM with Java 21 bytecode, Spring and JPA compiler plugins, KSP2 and the sp-core processor. */
class SpCoreModulePlugin : Plugin<Project> {
    override fun apply(project: Project) = with(project) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        pluginManager.apply("org.jetbrains.kotlin.plugin.spring")
        pluginManager.apply("org.jetbrains.kotlin.plugin.jpa")
        pluginManager.apply("com.google.devtools.ksp")

        // Entities need no `open`: allopen makes them (and their members) open for Hibernate proxies.
        extensions.configure(AllOpenExtension::class.java) {
            it.annotations("jakarta.persistence.Entity", "jakarta.persistence.MappedSuperclass", "jakarta.persistence.Embeddable")
        }

        // Gradle may run on a newer JDK than the Java 21 bytecode this stack targets.
        tasks.withType(JavaCompile::class.java).configureEach { it.options.release.set(JAVA_RELEASE) }
        extensions.configure(KotlinJvmProjectExtension::class.java) {
            it.compilerOptions.jvmTarget.set(JvmTarget.JVM_21)
            it.compilerOptions.freeCompilerArgs.addAll("-Xjdk-release=$JAVA_RELEASE", "-Xannotation-default-target=param-property")
        }

        dependencies.add("ksp", "$GROUP:sp-core-ksp:${SpCoreVersion.VALUE}")
        dependencies.add("implementation", "$GROUP:sp-core-annotations:${SpCoreVersion.VALUE}")
        extensions.configure(KspExtension::class.java) {
            it.arg("spcore.module", path)
            it.arg("spcore.version", SpCoreVersion.VALUE)
        }
    }

    internal companion object {
        const val GROUP = "io.github.spliterash.spcore"
        const val JAVA_RELEASE = 21
    }
}
