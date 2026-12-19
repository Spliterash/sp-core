plugins {
    id("spcore.kotlin-library")
    kotlin("plugin.spring")
    kotlin("plugin.jpa")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    api(platform(libs.findLibrary("spring-boot-bom").get()))
}
