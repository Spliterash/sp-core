package ru.spliterash.core.graphql

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.springframework.core.io.ClassPathResource
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

/**
 * `META-INF/sp-core/manifest.json` written by `spCoreAssembleSchema`: everything the runtime needs from the build (the errors of
 * every operation, constraints, references, searchable types). Read once at startup; no classpath is scanned.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class Manifest(
    val format: Int = 0,
    val operations: List<ManifestOperation> = emptyList(),
    val errors: List<ManifestError> = emptyList(),
    val entities: List<ManifestEntity> = emptyList(),
    val constraints: List<ManifestConstraint> = emptyList(),
    val references: List<ManifestReference> = emptyList(),
    val connections: List<ManifestConnection> = emptyList(),
) {
    fun operation(field: String): ManifestOperation? = operations.firstOrNull { it.field == field && it.kind == "MUTATION" }

    fun entity(name: String): ManifestEntity? = entities.firstOrNull { it.name == name }

    companion object {
        const val LOCATION = "META-INF/sp-core/manifest.json"
        const val SCHEMA_LOCATION = "META-INF/sp-core/schema.graphqls"

        private val mapper = JsonMapper.builder().addModule(KotlinModule.Builder().build())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build()

        /** Reads the manifest of the application from the classpath of `classLoader`. */
        fun load(classLoader: ClassLoader = Thread.currentThread().contextClassLoader ?: Manifest::class.java.classLoader): Manifest {
            val resource = ClassPathResource(LOCATION, classLoader)
            check(resource.exists()) { "$LOCATION is missing: apply the plugin 'io.github.spliterash.spcore.application' to the application module" }
            return resource.inputStream.use { mapper.readValue(it, Manifest::class.java) }
        }
    }
}
