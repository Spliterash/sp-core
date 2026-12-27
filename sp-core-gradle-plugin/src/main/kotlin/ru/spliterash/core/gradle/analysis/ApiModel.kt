package ru.spliterash.core.gradle.analysis

import groovy.json.JsonSlurper

/** What the KSP processor wrote into the module indexes (format 2), merged over all modules. */
internal class ApiModel(
    val entities: List<EntityM>,
    val enums: List<EnumM>,
    val json: List<JsonM>,
    val errors: List<ErrorM>,
    val actions: List<ActionM>,
    val connections: List<ConnM>,
    val references: List<RefM>,
    val operations: List<OpM>,
    val directives: DirectivesM = DirectivesM.NONE,
    val filterOperations: List<FilterOpM> = emptyList(),
    val permissions: List<PermM> = emptyList(),
    val queries: List<RootM> = emptyList(),
    val subscriptions: List<RootM> = emptyList(),
    val securityPredicates: List<SecurityPredicateM> = emptyList(),
) {
    val isEmpty get() = entities.isEmpty() && actions.isEmpty()

    /** Whether an entity can be put back to a revision, and so a whole change group can be undone. */
    val restorable get() = entities.any { "RESTORE" in it.mutations }

    fun entity(name: String) = entities.firstOrNull { it.name == name }

    companion object {
        val EMPTY = ApiModel(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        /** Merges the indexes of all artifacts; indexes of format 1 carry no model and are skipped. */
        fun load(scope: Scope): ApiModel {
            val parts = scope.artifacts.flatMap { a -> a.indexes.map { a.name to parse(it) } }.filter { it.second != null }.map { it.second!! }
            if (parts.isEmpty()) return EMPTY
            return ApiModel(
                parts.flatMap { it.entities }, parts.flatMap { it.enums }, parts.flatMap { it.json }, parts.flatMap { it.errors },
                parts.flatMap { it.actions }, parts.flatMap { it.connections }, parts.flatMap { it.references }, parts.flatMap { it.operations },
                DirectivesM(parts.flatMap { it.directives.definitions }.distinct().sorted(), parts.flatMap { it.directives.applications }.distinct()),
                parts.flatMap { it.filterOperations },
                parts.flatMap { it.permissions }, parts.flatMap { it.queries }, parts.flatMap { it.subscriptions },
                parts.flatMap { it.securityPredicates },
            )
        }

        @Suppress("UNCHECKED_CAST")
        private fun parse(text: String): ApiModel? {
            val root = JsonSlurper().parseText(text) as Map<String, Any?>
            if (root["entities"] == null) return null
            fun maps(key: String) = (root[key] as? List<Map<String, Any?>>).orEmpty()
            fun Map<String, Any?>.s(k: String) = this[k] as String
            fun Map<String, Any?>.so(k: String) = this[k] as String?
            fun Map<String, Any?>.b(k: String) = this[k] as Boolean
            fun Map<String, Any?>.l(k: String) = (this[k] as? List<String>).orEmpty()
            fun type(m: Map<String, Any?>) = TypeR(m.s("kind"), m.s("name"), m.b("list"), m.b("nullable"))
            fun field(m: Map<String, Any?>): FieldM {
                val input = m.b("input")
                val restrictedRead = (m["restricted"] as? Boolean) ?: false
                val restrictedWrite = (m["restrictedWrite"] as? Boolean) ?: (restrictedRead && input)
                return FieldM(
                    m.s("name"), type(m["type"] as Map<String, Any?>), input, m.b("required"), m.so("connection"), m.so("refTarget"),
                    m.b("acyclic"), m.so("fk"), restrictedRead, restrictedWrite, (m["filterable"] as? Boolean) ?: false, m.so("refField"),
                )
            }
            fun extraField(m: Map<String, Any?>) = ExtraFieldM(
                m.s("name"), type(m["type"] as Map<String, Any?>), m.b("required"), m.so("refTarget"), (m["restrictedWrite"] as? Boolean) ?: false,
            )
            fun extras(m: Map<String, Any?>) = ((m["extras"] as? List<Map<String, Any?>>).orEmpty()).map { x ->
                ExtraM(x.s("mutation"), x.s("class"), ((x["fields"] as? List<Map<String, Any?>>).orEmpty()).map(::extraField))
            }
            fun fields(m: Map<String, Any?>) = (m["fields"] as List<Map<String, Any?>>).map(::field)
            return ApiModel(
                maps("entities").map { e ->
                    EntityM(
                        e.s("name"), e.s("class"), e.s("plural"), e.s("table"), e.l("mutations"), e.b("bulk"), e.l("searchable"), e.b("referenced"), fields(e),
                        (e["constraints"] as List<Map<String, Any?>>).map { ConstraintM(it.s("name"), it.s("kind"), it.l("fields")) },
                        (e["audited"] as? Boolean) ?: false,
                        (e["meta"] as? Map<String, Any?>)?.let { MetaM(it.s("holder"), it.s("field"), it.b("mutations"), it.b("restricted")) },
                        (e["template"] as? Map<String, Any?>)?.let { TemplateEM(it.s("kind"), it.s("name")) },
                        (e["templated"] as? Map<String, Any?>)?.let { TemplatedM(it.s("link"), it.l("templates")) },
                        extras(e),
                        (e["subscribe"] as? Boolean) ?: false,
                        (e["principal"] as? Boolean) ?: false,
                    )
                },
                maps("enums").map { EnumM(it.s("name"), it.s("class"), it.l("values")) },
                maps("json").map { j ->
                    JsonM(
                        j.s("name"), j.s("class"), j.b("poly"), j.so("parent"), fields(j),
                        (j["subtypes"] as List<Map<String, Any?>>).map { it.s("class") to it.s("key") },
                    )
                },
                maps("errors").map { ErrorM(it.s("type"), it.s("class"), it.s("category"), fields(it)) },
                maps("actions").map { a ->
                    ActionM(
                        a.s("name"), a.s("owner"), a.s("function"), a.so("entity"),
                        (a["params"] as List<Map<String, Any?>>).map { it.s("name") to type(it["type"] as Map<String, Any?>) },
                        (a["result"] as Map<String, Any?>?)?.let(::type),
                        a.so("field"),
                    )
                },
                maps("connections").map { ConnM(it.s("parent"), it.s("name"), it.s("child"), it.so("field"), it.so("function"), (it["restricted"] as? Boolean) ?: false) },
                maps("references").map { RefM(it.s("owner"), it.s("field"), it.s("target"), it.s("kind"), it.so("jsonPath"), it.b("acyclic"), it.so("fk")) },
                maps("operations").map { OpM(it.s("field"), it.s("class"), it.s("method")) },
                (root["directives"] as? Map<String, Any?>)?.let { d ->
                    DirectivesM(
                        d.l("definitions"),
                        ((d["applications"] as? List<Map<String, Any?>>).orEmpty()).map { it.s("target") to it.s("directive") },
                    )
                } ?: DirectivesM.NONE,
                maps("filterOperations").map { FilterOpM(it.s("name"), it.s("class"), it.l("filters"), it.s("valueType")) },
                maps("permissions").map { PermM(it.s("key"), it.so("type"), it.s("operation"), it.b("conditional")) },
                maps("queries").map { RootM(it.s("entity"), it.s("name")) },
                maps("subscriptions").map { RootM(it.s("entity"), it.s("name")) },
                maps("securityPredicates").map { SecurityPredicateM(it.s("entity"), it.s("name"), it.s("class")) },
            )
        }
    }
}
