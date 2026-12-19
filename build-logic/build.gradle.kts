plugins { `kotlin-dsl` }

// Gradle itself runs on the host JDK; classes of the convention plugins are Java 21 as well.
tasks.withType<JavaCompile>().configureEach { options.release = 21 }
kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21 } }

dependencies {
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.kotlin.allopen)
    implementation(libs.kotlin.noarg)
    implementation(libs.dokka.gradle.plugin)
    implementation(libs.vanniktech.publish.plugin)
}
