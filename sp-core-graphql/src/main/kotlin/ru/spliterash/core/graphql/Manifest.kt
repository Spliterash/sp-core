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

@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestOperation(val kind: String = "", val field: String? = null, val entry: String = "", val errors: List<String> = emptyList(), val wrapper: String? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestError(val type: String = "", val className: String = "", val category: String = "")

@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestEntity(
    val name: String = "",
    val className: String = "",
    val plural: String = "",
    val table: String = "",
    val mutations: List<String> = emptyList(),
    val bulk: Boolean = false,
    val searchable: List<String> = emptyList(),
    val audited: Boolean = false,
    val meta: ManifestMeta? = null,
)

/** The entity is a meta property of [holder]; the holder's field is [field]. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestMeta(val holder: String = "", val field: String = "", val mutations: Boolean = false, val restricted: Boolean = false)

/** A constraint of the database an entity declares: `kind` is UNIQUE, FK, DB (static SQL: partial unique, exclusion) or CHECK. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestConstraint(
    val name: String = "",
    val table: String = "",
    val kind: String = "",
    val entity: String = "",
    val fields: List<String> = emptyList(),
    val target: String? = null,
)

/** A place that refers to an entity: a foreign key (`kind` FK) or an id inside a JSON column (`kind` JSON, with the SQL/JSON path). */
@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestReference(
    val owner: String = "",
    val field: String = "",
    val target: String = "",
    val kind: String = "",
    val jsonPath: String? = null,
    val acyclic: Boolean = false,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ManifestConnection(val parent: String = "", val name: String = "", val child: String = "", val field: String? = null, val custom: Boolean = false)
