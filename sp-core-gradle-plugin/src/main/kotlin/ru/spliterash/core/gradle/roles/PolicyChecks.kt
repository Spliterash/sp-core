package ru.spliterash.core.gradle.roles

import graphql.language.ObjectTypeDefinition
import graphql.parser.Parser
import org.objectweb.asm.tree.AnnotationNode
import ru.spliterash.core.gradle.analysis.ApiModel
import ru.spliterash.core.gradle.analysis.Artifact

/** Checks that tie the code and the schema to the permission catalog (design, sections 2 and 4). */
internal object PolicyChecks {
    private val FORBIDDEN = mapOf(
        "Lorg/springframework/security/access/prepost/PreAuthorize;" to "@PreAuthorize",
        "Lorg/springframework/security/access/prepost/PostAuthorize;" to "@PostAuthorize",
        "Lorg/springframework/security/access/annotation/Secured;" to "@Secured",
    )

    /** Permissions are roles in YAML and generated constants in code: Spring's string-based method security must not be used. */
    fun forbiddenAnnotations(project: Artifact): List<String> {
        val out = ArrayList<String>()
        fun scan(annotations: List<AnnotationNode>?, where: String) =
            annotations.orEmpty().forEach { a -> FORBIDDEN[a.desc]?.let { out += "${where}: ${it} is forbidden, permissions come from the roles and the generated constants of the catalog" } }
        for (c in project.classes) {
            val name = c.name.replace('/', '.')
            scan(c.visibleAnnotations.orEmpty() + c.invisibleAnnotations.orEmpty(), "class ${name}")
            for (m in c.methods) scan(m.visibleAnnotations.orEmpty() + m.invisibleAnnotations.orEmpty(), "class ${name}, method ${m.name}")
        }
        return out.sorted()
    }

    /**
     * Every root field of Mutation is a generated CRUD mutation, an @Action, a function of GlobalActions or one of the runtime's own;
     * every field of Subscription is declared with @ApiSubscription. The permission each one needs is then known from the catalog.
     */
    private val SELF_CHECKED = setOf("applyTemplate", "bulkApplyTemplates", "restoreTemplateKeys")

    fun rootFields(schema: String, model: ApiModel): List<String> {
        val mutations = HashMap<String, String>()
        for (e in model.entities) {
            if ("CREATE" in e.mutations) mutations["create${e.name}"] = "${e.name}.create"
            if ("UPDATE" in e.mutations) {
                mutations["update${e.name}"] = "${e.name}.update"
                if (e.bulk) mutations["bulkUpdate${e.name}"] = "${e.name}.update"
            }
            if ("DELETE" in e.mutations) mutations["delete${e.name}"] = "${e.name}.delete"
            if ("RESTORE" in e.mutations) mutations["restore${e.name}"] = "${e.name}.history"
            if (e.bulk && e.templated != null) mutations["bulkRevert${e.name}ToTemplate"] = "${e.name}.actions.revertToTemplate"
            // A meta is changed with the right to update its holder.
            e.meta?.takeIf { it.mutations }?.let { m -> listOf("attach", "update", "detach").forEach { mutations[it + e.name] = "${m.holder}.update" } }
        }
        for (a in model.actions) mutations[a.field ?: if (a.entity != null) a.name + a.entity else a.name] = if (a.entity != null) "${a.entity}.actions.${a.name}" else "global.${a.name}"
        for (g in RolePolicyBuilder.BUILTIN_GLOBALS) mutations[g] = "global.$g"
        val subscriptions = model.subscriptions.associate { it.name to "${it.entity}.subscriptions.${it.name}" } +
            model.entities.filter { it.subscribe }.associate { "on${it.name}" to "${it.name}.subscribe" } +
            model.connections.filter { c -> c.function == null && model.entity(c.child)?.subscribe == true }.associate { "on${it.parent}${it.name.replaceFirstChar { c -> c.uppercase() }}" to "${it.child}.subscribe" }
        val known = model.permissions.map { it.key }.toSet() + RolePolicyBuilder.BUILTIN_GLOBALS.map { "global.$it" }
        val out = ArrayList<String>()
        val types = Parser().parseDocument(graphql.parser.ParserEnvironment.newParserEnvironment().document(schema).parserOptions(graphql.parser.ParserOptions.getDefaultSdlParserOptions()).build()).definitions.filterIsInstance<ObjectTypeDefinition>()
        for (t in types.filter { it.name == "Mutation" }) for (f in t.fieldDefinitions) {
            val key = mutations[f.name]
            // The right depends on the template of the instance the caller names, so the runtime checks it per instance.
            if (f.name in SELF_CHECKED) continue
            if (key == null) out += "Mutation.${f.name} has no permission: make it a generated CRUD mutation, an @Action of an entity or a function of GlobalActions"
            else if (key !in known) out += "Mutation.${f.name} needs the permission '${key}', which is not in the catalog"
        }
        for (t in types.filter { it.name == "Subscription" }) for (f in t.fieldDefinitions) {
            val key = subscriptions[f.name]
            if (key == null) out += "Subscription.${f.name} has no permission: declare it with @ApiSubscription(Entity::class, \"${f.name}\")"
            else if (key !in known) out += "Subscription.${f.name} needs the permission '${key}', which is not in the catalog"
        }
        return out
    }
}
