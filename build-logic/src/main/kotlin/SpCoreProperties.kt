import org.gradle.api.Project
import java.io.File
import java.util.Properties

/** Shared `gradle.properties` of the sp-core repository: the main build and the plugin build both read it. */
fun Project.spCoreProperties(): Properties {
    val file = generateSequence(rootDir) { it.parentFile }
        .map { File(it, "gradle.properties") }
        .first { it.isFile && it.readText().contains("spcore.repoUrl") }
    return Properties().apply { file.inputStream().use(::load) }
}

fun Project.catalogVersion(alias: String): String =
    extensions.getByType(org.gradle.api.artifacts.VersionCatalogsExtension::class.java).named("libs").findVersion(alias).get().requiredVersion
