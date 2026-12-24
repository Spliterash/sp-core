package ru.spliterash.core.ksp

import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import ru.spliterash.core.annotations.Action
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiExtra
import ru.spliterash.core.annotations.ApiQuery
import ru.spliterash.core.annotations.ApiSecurityPredicate
import ru.spliterash.core.annotations.ApiSubscription
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.EntityReference
import ru.spliterash.core.annotations.Hidden
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Meta
import ru.spliterash.core.annotations.Restricted
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.annotations.Templated

/**
 * Reads the declarations of the module, writes the generated Kotlin source (inputs, decoders, mappers, snapshots, metamodel,
 * descriptors, mutations) and `META-INF/sp-core/index/<module>.json`, the model the application build assembles the schema from.
 *
 * The index is always written, even for a module without declarations, because the application build treats
 * a missing index as "the sp-core plugin is not applied to this module".
 */
class ModuleIndexGenerator(
    private val module: String,
    private val version: String,
    private val contributors: List<SchemaDirectiveContributor> = java.util.ServiceLoader.load(SchemaDirectiveContributor::class.java, SchemaDirectiveContributor::class.java.classLoader).toList(),
) : SpCoreGenerator {
    private val declarations = HashSet<IndexDeclaration>()
    private var model: ModuleModel? = null
    private var machines: List<Extractor.MachineDeclaration> = emptyList()
    private var operations: List<Map<String, Any?>> = emptyList()
    private var directives = DirectiveContribution(emptyList(), emptyList())
    private val services = HashMap<String, MutableList<String>>()

    override fun process(resolver: Resolver, environment: SymbolProcessorEnvironment): List<KSAnnotated> {
        for (annotation in ANNOTATIONS) {
            for (symbol in resolver.getSymbolsWithAnnotation(annotation)) declarations += symbol.toDeclaration(annotation)
        }
        // The model is read once, in the first round; later rounds only see the files this processor generated.
        if (model == null) {
            try {
                val extractor = Extractor(resolver, environment.logger)
                val m = extractor.extract()
                machines = extractor.stateMachines()
                model = m
                directives = contributors.map { it.contribute(resolver, m) }.let { all ->
                    DirectiveContribution(all.flatMap { it.definitions }.distinct().sorted(), all.flatMap { it.applications }.distinct().sortedWith(compareBy({ it.target }, { it.directive })))
                }
                generate(m, environment)
            } catch (e: ApiModelException) {
                environment.logger.error(e.message ?: "sp-core: invalid API declaration")
                model = ModuleModel(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
            }
        }
        return emptyList()
    }

    private fun generate(m: ModuleModel, environment: SymbolProcessorEnvironment) {
        val json = m.json.associateBy { it.fqn }
        val entityFqn = m.entities.associate { it.name to it.fqn }
        val ops = ArrayList<Map<String, Any?>>()
        val permissions = Catalog.of(m)
        fun file(fqn: String, suffix: String, text: String) {
            environment.codeGenerator.createNewFile(Dependencies.ALL_FILES, Generator.pkg(fqn), Generator.simple(fqn) + suffix, "kt")
                .use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }
        for (e in m.entities) {
            val incoming = m.references.any { it.target == e.name }
            file(e.fqn, "Api", Generator.entity(e, json, incoming, permissions))
            val crud = Generator.pkg(e.fqn).let { if (it.isEmpty()) "" else "$it." } + Generator.simple(e.fqn) + "CrudMutations"
            if ("CREATE" in e.mutations) ops += op("create" + e.name, crud, "create")
            if ("UPDATE" in e.mutations) ops += op("update" + e.name, crud, "update")
            if ("DELETE" in e.mutations) ops += op("delete" + e.name, crud, "delete")
            if ("RESTORE" in e.mutations) ops += op("restore" + e.name, crud, "restore")
            if (e.bulk) ops += op("bulkUpdate" + e.name, crud, "bulkUpdate")
            if (e.meta?.mutations == true) {
                file(e.fqn, "MetaMutations", MetaGenerator.mutations(e))
                for ((method, field) in MetaGenerator.fields(e)) ops += op(field, MetaGenerator.className(e), method)
            }
        }
        for (t in m.templates) file(t.fqn, "TemplateApi", TemplateGenerator.template(t))
        for (e in m.entities.filter { it.templated != null }) {
            file(e.fqn, "Templated", TemplateGenerator.templated(e))
            if (e.bulk) ops += op("bulkRevert" + e.name + "ToTemplate", Generator.pkg(e.fqn).let { if (it.isEmpty()) "" else "$it." } + Generator.simple(e.fqn) + "BulkRevertMutations", "bulkRevert")
            environment.codeGenerator.createNewFile(Dependencies.ALL_FILES, "META-INF.sp-core.static.after", "templated_" + e.table, "sql").use { it.write(TemplateGenerator.staticSql(e).toByteArray(Charsets.UTF_8)) }
        }
        for (j in m.json) file(j.fqn, "Json", Generator.jsonClass(j, json))
        for (d in m.dispatchers) file(d.root, "Dispatcher", Generator.dispatcher(d))
        for ((owner, actions) in m.actions.groupBy { it.ownerFqn }) {
            file(owner, "Mutations", Generator.actionOwner(owner, actions, entityFqn))
            val cls = Generator.pkg(owner).let { if (it.isEmpty()) "" else "$it." } + Generator.simple(owner) + "Mutations"
            for (a in actions) ops += op(Generator.actionField(a), cls, a.function)
        }
        for ((owner, list) in m.connections.filter { it.ownerFqn != null }.groupBy { it.ownerFqn!! }) file(owner, "Connections", Generator.customConnections(owner, list, entityFqn))
        for (p in m.securityPredicates) file(p.fqn, "Registration", Generator.securityPredicateRegistration(p))
        for (err in m.errors) {
            file(err.fqn, "Fields", Generator.errorSerializer(err))
            services.getOrPut("ru.spliterash.core.annotations.ErrorFields") { ArrayList() } += Generator.pkg(err.fqn).let { if (it.isEmpty()) "" else "$it." } + Generator.simple(err.fqn) + "Fields"
        }
        operations = ops.sortedBy { it["field"] as String }
    }

    private fun op(field: String, cls: String, method: String): Map<String, Any?> = linkedMapOf("field" to field, "class" to cls, "method" to method)

    override fun finish(environment: SymbolProcessorEnvironment) {
        val index = linkedMapOf<String, Any?>(
            "format" to 2, "spCoreVersion" to version, "module" to module,
            "declarations" to declarations.sortedWith(compareBy({ it.owner }, { it.name }, { it.annotation }, { it.kind }))
                .map { linkedMapOf("kind" to it.kind, "annotation" to it.annotation, "owner" to it.owner, "name" to it.name) },
        )
        model?.let { index += ModelJson.model(it, operations, directives) }
        environment.codeGenerator.createNewFile(Dependencies.ALL_FILES, "META-INF.sp-core.index", fileName(module), "json")
            .use { it.write(JsonWriter.render(index).toByteArray(Charsets.UTF_8)) }
        if (machines.isNotEmpty()) {
            // The build runs the machines (ExportMain) to draw them and to put @stateMachine on the state field: this is where it finds them.
            val listing = linkedMapOf<String, Any?>("machines" to machines.map { linkedMapOf("class" to it.fqn, "name" to it.name, "entity" to it.entityName, "logged" to it.logged) })
            environment.codeGenerator.createNewFile(Dependencies.ALL_FILES, "META-INF.sp-core", "state-machines", "json")
                .use { it.write(JsonWriter.render(listing).toByteArray(Charsets.UTF_8)) }
        }
        for ((service, classes) in services) {
            environment.codeGenerator.createNewFile(Dependencies.ALL_FILES, "META-INF.services", service, "")
                .use { it.write((classes.sorted().joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)) }
        }
    }

    private fun KSAnnotated.toDeclaration(annotation: String): IndexDeclaration =
        when (this) {
            is KSClassDeclaration -> IndexDeclaration("CLASS", annotation, ownerOf(this), simpleName.asString())
            is KSFunctionDeclaration -> IndexDeclaration("FUNCTION", annotation, ownerOf(this), simpleName.asString())
            is KSPropertyDeclaration -> IndexDeclaration("PROPERTY", annotation, ownerOf(this), simpleName.asString())
            else -> IndexDeclaration("OTHER", annotation, "", toString())
        }

    private fun ownerOf(declaration: com.google.devtools.ksp.symbol.KSDeclaration): String =
        declaration.parentDeclaration?.qualifiedName?.asString() ?: declaration.packageName.asString()

    companion object {
        val ANNOTATIONS: List<String> = listOf(
            Api::class, ApiExtra::class, ApiSecurityPredicate::class, Input::class, Hidden::class, Restricted::class, Connection::class,
            Action::class, EntityReference::class, Meta::class, Templated::class, Searchable::class, ApiQuery::class, ApiSubscription::class,
        ).map { it.qualifiedName!! }

        /** `:economy` becomes `economy`, `:a:b` becomes `a-b`, the root project `root`. */
        fun fileName(module: String): String = module.trim(':').replace(':', '-').ifEmpty { "root" }
    }
}
