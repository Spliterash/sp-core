package ru.spliterash.core.gradle.roles

import groovy.json.JsonOutput
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.MarkedYAMLException
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.nodes.MappingNode
import org.yaml.snakeyaml.nodes.Node
import org.yaml.snakeyaml.nodes.ScalarNode
import org.yaml.snakeyaml.nodes.SequenceNode
import org.yaml.snakeyaml.nodes.Tag
import ru.spliterash.core.gradle.analysis.ApiModel
import java.io.File
import java.io.StringReader
import java.security.MessageDigest

/**
 * Parses the role files (`roles/` directory), checks every key, name and condition against the permission catalog and the metamodel, and compiles the roles
 * into the structure the runtime reads. Every problem of every file is collected, each with `file:line:column`.
 */
internal object RolePolicyBuilder {
    /** Global permissions the runtime modules declare themselves (scheduled operations, persisted queries), not the code of the application. */
    val BUILTIN_GLOBALS = listOf("scheduleOperation", "cancelScheduledOperation", "customQuery", "uploadPersistedQueries", "reloadPersistedQueries", "rollbackChangeGroup")

    private val OPERATIONS = listOf("read", "create", "update", "delete", "history")
    private val ENUMERATIONS = listOf("relations", "queries", "subscriptions")
    private val TOP_KEYS = listOf("role", "extends", "grants", "global")
    private val BLOCK_KEYS = OPERATIONS + listOf("list", "subscribe") + ENUMERATIONS + listOf("actions", "fields")

    fun catalog(model: ApiModel): CatalogModel {
        val generated = model.permissions.associate { it.key to it.conditional }
        val hash = MessageDigest.getInstance("SHA-256").digest(generated.keys.sorted().joinToString("\n").toByteArray()).joinToString("") { "%02x".format(it) }
        return CatalogModel(generated + BUILTIN_GLOBALS.associate { "global.$it" to false }, hash)
    }

    fun metamodel(model: ApiModel) = Metamodel(
        model.entities.associateBy { it.name },
        model.enums.associate { it.name to it.values },
        model.securityPredicates.groupBy({ it.entity }, { it.name }).mapValues { it.value.toSet() },
    )

    fun build(rolesDirectory: File?, model: ApiModel): PolicyResult {
        val catalog = catalog(model)
        val files = rolesDirectory?.takeIf { it.isDirectory }?.listFiles { f -> f.isFile && f.name.endsWith(".yml") }?.sortedBy { it.name }.orEmpty()
        val errors = ArrayList<String>()
        val parsed = files.map { FileParser(rolesDirectory!!.name + "/" + it.name, it.name.removeSuffix(".yml"), catalog, model, errors).parse(it.readText()) }
        val byName = parsed.filterNotNull().associateBy { it.name }
        // Roles refer to each other: check the references and cycles once all files are read.
        for (role in parsed.filterNotNull()) for ((name, pos) in role.extends) {
            if (name !in byName && name != "anonymous") errors += "${pos}: the role '${name}' in 'extends' does not exist (roles: ${byName.keys.sorted().joinToString()})"
        }
        for (role in parsed.filterNotNull()) cycle(role.name, byName)?.let { errors += "${role.extendsPos}: roles extend each other in a cycle: ${it.joinToString(" -> ")}" }
        if (errors.isNotEmpty()) return PolicyResult(null, errors.distinct())
        val roles = byName.values.sortedBy { it.name }.map { role ->
            linkedMapOf(
                "name" to role.name,
                "extends" to role.extends.map { it.first },
                "grants" to role.grants.entries.sortedBy { it.key }.map { (key, conditions) ->
                    if (conditions == null) linkedMapOf("key" to key) else linkedMapOf("key" to key, "conditions" to conditions)
                },
            )
        }
        return PolicyResult(linkedMapOf("catalogHash" to catalog.hash, "roles" to roles), emptyList())
    }

    private fun cycle(start: String, roles: Map<String, ParsedRole>): List<String>? {
        fun walk(name: String, path: List<String>): List<String>? {
            if (name in path) return path.dropWhile { it != name } + name
            val role = roles[name] ?: return null
            for ((next, _) in role.extends) walk(next, path + name)?.let { return it }
            return null
        }
        return walk(start, emptyList())?.takeIf { it.first() == start }
    }

    fun toJson(policy: Map<String, Any?>): String = JsonOutput.toJson(policy)

    /** A role: grants map a catalog key to its conditions, or to null when unconditional. */
    private class ParsedRole(val name: String, val extends: List<Pair<String, String>>, val extendsPos: String, val grants: Map<String, List<Map<String, Any?>>?>)

    private class FileParser(
        private val display: String,
        private val expectedName: String,
        private val catalog: CatalogModel,
        private val model: ApiModel,
        private val errors: MutableList<String>,
    ) {
        private val meta = metamodel(model)

        private fun pos(n: Node) = "${display}:${n.startMark.line + 1}:${n.startMark.column + 1}"
        private fun error(n: Node, message: String) { errors += "${pos(n)}: ${message}" }

        fun parse(text: String): ParsedRole? {
            val root = try {
                Yaml(LoaderOptions().apply { isAllowDuplicateKeys = true }).compose(StringReader(text))
            } catch (e: MarkedYAMLException) {
                errors += "${display}:${(e.problemMark?.line ?: 0) + 1}:${(e.problemMark?.column ?: 0) + 1}: invalid YAML: ${e.problem ?: e.message}"
                return null
            } catch (e: YAMLException) {
                errors += "${display}:1:1: invalid YAML: ${e.message}"
                return null
            }
            if (root == null) { errors += "${display}:1:1: the file is empty"; return null }
            val top = mapping(root, "the file") ?: return null
            val entries = entries(top, TOP_KEYS, "a top-level key")
            var name: String? = null
            val extends = ArrayList<Pair<String, String>>()
            var extendsPos = pos(root)
            val grants = LinkedHashMap<String, List<Map<String, Any?>>?>()
            val roleEntry = entries["role"]
            if (roleEntry == null) error(root, "the key 'role' is missing")
            else {
                val v = scalar(roleEntry.second, "'role'")
                if (v != null) {
                    if (v.value != expectedName) error(v, "the role is '${v.value}' but the file is named '${expectedName}.yml': they must be equal")
                    name = v.value
                }
            }
            entries["extends"]?.let { (k, v) ->
                extendsPos = pos(k)
                val seq = v as? SequenceNode ?: return@let error(v, "'extends' is a list of role names")
                seq.value.forEach { item -> scalar(item, "a role name")?.let { extends += it.value to pos(it) } }
            }
            entries["grants"]?.let { (_, v) -> mapping(v, "'grants'")?.let { grantsOf(it, grants) } }
            entries["global"]?.let { (_, v) -> mapping(v, "'global'")?.let { globalsOf(it, grants) } }
            return if (name == null) null else ParsedRole(expectedName, extends, extendsPos, grants)
        }

        private fun grantsOf(node: MappingNode, out: MutableMap<String, List<Map<String, Any?>>?>) {
            for ((key, value) in entries(node, null, "").values) {
                val type = (key as ScalarNode).value
                val entity = model.entities.firstOrNull { it.name == type }
                if (entity == null) {
                    error(key, "unknown type '${type}' (types: ${model.entities.map { it.name }.sorted().joinToString()})")
                    continue
                }
                val block = mapping(value, "'${type}'") ?: continue
                for ((k2, v2) in entries(block, BLOCK_KEYS, "a key of '${type}'").values) typeKey(type, k2 as ScalarNode, v2, out)
            }
        }

        private fun typeKey(type: String, key: ScalarNode, value: Node, out: MutableMap<String, List<Map<String, Any?>>?>) {
            when (val name = key.value) {
                in OPERATIONS -> grant("${type}.${name}", type, key, value, out)
                "list" -> grant("${type}.list", type, key, value, out)
                "subscribe" -> grant("${type}.subscribe", type, key, value, out)
                in ENUMERATIONS -> mapping(value, "'${name}'")?.let { m -> for ((k, v) in entries(m, null, "").values) grant("${type}.${name}.${(k as ScalarNode).value}", type, k as ScalarNode, v, out) }
                "actions" -> mapping(value, "'actions'")?.let { m -> for ((k, v) in entries(m, null, "").values) grant("${type}.actions.${(k as ScalarNode).value}", type, k as ScalarNode, v, out) }
                "fields" -> mapping(value, "'fields'")?.let { fields(type, it, out) }
            }
        }

        private fun fields(type: String, node: MappingNode, out: MutableMap<String, List<Map<String, Any?>>?>) {
            val entity = model.entities.first { it.name == type }
            for ((key, value) in entries(node, null, "").values) {
                val field = (key as ScalarNode).value
                if (field == "*") { error(key, "the wildcard '*' is not supported: list every closed field of '${type}' explicitly"); continue }
                if (model.entities.any { it.meta?.holder == type && it.meta.field == field && it.meta.restricted }) {
                    val block = mapping(value, "'${field}'") ?: continue
                    for ((k2, v2) in entries(block, listOf("read"), "a key of the closed meta '${field}' (read)").values) grant("${type}.fields.${field}.read", type, k2 as ScalarNode, v2, out)
                    continue
                }
                val f = entity.fields.firstOrNull { it.name == field }
                val extraField = if (f == null) entity.extras.flatMap { it.fields }.firstOrNull { it.name == field } else null
                when {
                    f == null && extraField == null -> { error(key, "'${type}' has no field '${field}'"); continue }
                    f != null && !f.restrictedRead && !f.restrictedWrite -> { error(key, "the field '${field}' of '${type}' is public (not @Restricted): it needs no grant"); continue }
                    extraField != null && !extraField.restrictedWrite -> { error(key, "the field '${field}' of '${type}' is public (not @Restricted): it needs no grant"); continue }
                }
                val block = mapping(value, "'${field}'") ?: continue
                for ((k2, v2) in entries(block, listOf("read", "write"), "a key of the field '${field}' (read or write)").values) {
                    grant("${type}.fields.${field}.${(k2 as ScalarNode).value}", type, k2 as ScalarNode, v2, out)
                }
            }
        }

        private fun globalsOf(node: MappingNode, out: MutableMap<String, List<Map<String, Any?>>?>) {
            for ((key, value) in entries(node, null, "").values) grant("global.${(key as ScalarNode).value}", null, key as ScalarNode, value, out)
        }

        /** One grant: the key must be in the catalog, the value true, a condition or a list of conditions (only where the permission allows it). */
        private fun grant(permission: String, type: String?, key: ScalarNode, value: Node, out: MutableMap<String, List<Map<String, Any?>>?>) {
            val conditional = catalog.conditional[permission]
            if (conditional == null) {
                error(key, unknownPermission(permission, type, key.value))
                return
            }
            if (value is ScalarNode && value.tag == Tag.BOOL && value.value == "false") return error(value, "'false' is not a grant: a permission is denied by leaving it out")
            if (value is ScalarNode && value.tag == Tag.NULL) return error(value, "an empty grant: write 'true', a condition or a list of conditions, or leave the permission out")
            if (value is ScalarNode && value.tag == Tag.BOOL) { out[permission] = null; return }
            if (!conditional) return error(value, "'${permission}' accepts only 'true': which rows the caller may list is decided by the condition of '${type}.read'")
            val expressions = when (value) {
                is ScalarNode -> listOf(value)
                is SequenceNode -> {
                    if (value.value.isEmpty()) return error(value, "an empty list of conditions: leave the permission out to deny it")
                    value.value.map { it as? ScalarNode ?: return error(it, "a condition is a string") }
                }
                else -> return error(value, "a grant is 'true', a condition or a list of conditions")
            }
            val checker = ConditionChecker(meta, type!!)
            val compiled = ArrayList<Map<String, Any?>>()
            var failed = false
            for (e in expressions) {
                if (e.tag == Tag.BOOL) { error(e, "a list of conditions cannot contain '${e.value}'"); failed = true; continue }
                try {
                    compiled += checker.check(ConditionParser.parse(e.value))
                } catch (c: ConditionError) {
                    val quoted = if (e.scalarStyle.char != null) 1 else 0
                    errors += "${display}:${e.startMark.line + 1}:${e.startMark.column + 1 + quoted + c.offset}: ${c.message} (in ${permission}: ${e.value})"
                    failed = true
                }
            }
            if (!failed) out[permission] = compiled
        }

        private fun unknownPermission(permission: String, type: String?, key: String): String {
            if (type == null) return "unknown global action '${key}' (global actions: ${catalog.keys.filter { it.startsWith("global.") }.map { it.removePrefix("global.") }.sorted().joinToString()})"
            val operation = permission.removePrefix("${type}.")
            val known = catalog.keys.filter { it.startsWith("${type}.") }.map { it.removePrefix("${type}.") }.sorted()
            val hint = when {
                operation in listOf("create", "update", "delete") -> "'${type}' has no ${operation} mutation"
                operation == "history" -> "'${type}' is not audited (@Audited), it has no history"
                operation.endsWith(".write") -> "the field is not an @Input of '${type}', it cannot be written"
                operation.endsWith(".read") -> "the field of '${type}' is readable without a grant (@Restricted(Restrict.WRITE))"
                else -> "'${type}' has no permission '${operation}'"
            }
            return "${hint} (permissions of ${type}: ${known.joinToString()})"
        }

        // ---- yaml helpers

        private fun mapping(n: Node, what: String): MappingNode? = (n as? MappingNode) ?: run { error(n, "${what} must be a mapping"); null }

        private fun scalar(n: Node, what: String): ScalarNode? = (n as? ScalarNode) ?: run { error(n, "${what} must be a plain value"); null }

        /** The entries of a mapping by key; a repeated key is reported at its second occurrence, and an unknown one when [allowed] is given. */
        private fun entries(m: MappingNode, allowed: List<String>?, what: String): Map<String, Pair<Node, Node>> {
            val out = LinkedHashMap<String, Pair<Node, Node>>()
            for (t in m.value) {
                val k = t.keyNode as? ScalarNode ?: run { error(t.keyNode, "a key must be a plain name"); continue }
                if (allowed != null && k.value !in allowed) { error(k, "unknown key '${k.value}' in ${what}: expected one of ${allowed.joinToString()}"); continue }
                if (k.value in out) { error(k, "the key '${k.value}' is given twice"); continue }
                out[k.value] = k to t.valueNode
            }
            return out
        }
    }
}
