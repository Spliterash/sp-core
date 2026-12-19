package ru.spliterash.core.ksp

import com.google.devtools.ksp.getClassDeclarationByName
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import ru.spliterash.core.annotations.Action
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.EntityReference
import ru.spliterash.core.annotations.Hidden
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Meta
import ru.spliterash.core.annotations.Restricted
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.annotations.Templated

/**
 * Writes `META-INF/sp-core/index/<module>.json`: the sp-core declarations of the module.
 *
 * The file is always written, even for a module without declarations, because the application build treats
 * a missing index as "the sp-core plugin is not applied to this module".
 */
class ModuleIndexGenerator(private val module: String, private val version: String) : SpCoreGenerator {
    private val declarations = HashSet<IndexDeclaration>()

    override fun process(resolver: Resolver, environment: SymbolProcessorEnvironment): List<KSAnnotated> {
        for (annotation in ANNOTATIONS) {
            for (symbol in resolver.getSymbolsWithAnnotation(annotation)) {
                declarations += symbol.toDeclaration(annotation, environment)
            }
        }
        return emptyList()
    }

    override fun finish(environment: SymbolProcessorEnvironment) {
        val json = IndexJson.render(version, module, declarations)
        environment.codeGenerator
            .createNewFile(Dependencies.ALL_FILES, "META-INF.sp-core.index", fileName(module), "json")
            .use { it.write(json.toByteArray(Charsets.UTF_8)) }
    }

    private fun KSAnnotated.toDeclaration(annotation: String, environment: SymbolProcessorEnvironment): IndexDeclaration =
        when (this) {
            is KSClassDeclaration -> IndexDeclaration("CLASS", annotation, ownerOf(this), simpleName.asString())
            is KSFunctionDeclaration -> IndexDeclaration("FUNCTION", annotation, ownerOf(this), simpleName.asString())
            is KSPropertyDeclaration -> IndexDeclaration("PROPERTY", annotation, ownerOf(this), simpleName.asString())
            else -> error("@$annotation on an unsupported element: $this")
        }

    private fun ownerOf(declaration: com.google.devtools.ksp.symbol.KSDeclaration): String =
        declaration.parentDeclaration?.qualifiedName?.asString() ?: declaration.packageName.asString()

    companion object {
        val ANNOTATIONS: List<String> = listOf(
            Api::class, Input::class, Hidden::class, Restricted::class, Connection::class,
            Action::class, EntityReference::class, Meta::class, Templated::class, Searchable::class,
        ).map { it.qualifiedName!! }

        /** `:economy` becomes `economy`, `:a:b` becomes `a-b`, the root project `root`. */
        fun fileName(module: String): String = module.trim(':').replace(':', '-').ifEmpty { "root" }
    }
}

/** One element of the module index. [owner] is the enclosing class, or the package for top-level elements. */
data class IndexDeclaration(val kind: String, val annotation: String, val owner: String, val name: String)

/** Canonical JSON writer: fixed key order, no whitespace, so the same module always yields the same bytes. */
internal object IndexJson {
    fun render(version: String, module: String, declarations: Collection<IndexDeclaration>): String {
        val sorted = declarations.sortedWith(compareBy({ it.owner }, { it.name }, { it.annotation }, { it.kind }))
        return buildString {
            append("{\"format\":1,\"spCoreVersion\":").append(quote(version))
            append(",\"module\":").append(quote(module))
            append(",\"declarations\":[")
            sorted.forEachIndexed { i, d ->
                if (i > 0) append(',')
                append("{\"kind\":").append(quote(d.kind))
                append(",\"annotation\":").append(quote(d.annotation))
                append(",\"owner\":").append(quote(d.owner))
                append(",\"name\":").append(quote(d.name)).append('}')
            }
            append("]}\n")
        }
    }

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}
