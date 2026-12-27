package ru.spliterash.core.ksp

/** The part of the module index that describes the API model (format 2). */
internal object ModelJson {
    fun type(t: TypeRef): Map<String, Any?> = linkedMapOf("kind" to t.kind.name, "name" to t.name, "class" to t.fqn, "list" to t.list, "nullable" to t.nullable)

    fun field(f: FieldModel): Map<String, Any?> = linkedMapOf(
        "name" to f.name, "type" to type(f.type), "input" to f.input, "required" to f.required,
        "connection" to f.connection, "refTarget" to f.refTarget, "refField" to f.refField, "acyclic" to f.acyclic, "fk" to f.fkName,
        "restricted" to f.restrictedRead, "restrictedWrite" to f.restrictedWrite, "filterable" to f.filterable,
    )

    fun extraField(f: ExtraFieldModel): Map<String, Any?> = linkedMapOf(
        "name" to f.name, "type" to type(f.type), "required" to f.required,
        "refTarget" to f.refTarget, "restrictedWrite" to f.restrictedWrite,
    )

    fun model(m: ModuleModel, operations: List<Map<String, Any?>>, directives: DirectiveContribution): Map<String, Any?> = linkedMapOf<String, Any?>(
        "entities" to m.entities.map { e ->
            linkedMapOf<String, Any?>(
                "name" to e.name, "class" to e.fqn, "plural" to e.plural, "table" to e.table,
                "mutations" to e.mutations, "bulk" to e.bulk, "searchable" to e.searchable, "referenced" to e.referenced, "audited" to e.audited, "subscribe" to e.subscribe, "principal" to e.principal,
                "template" to e.template?.let { linkedMapOf("kind" to it.kind, "name" to it.name) },
                "templated" to e.templated?.let { linkedMapOf("link" to it.link, "templates" to it.templates) },
                "meta" to e.meta?.let { linkedMapOf("holder" to it.holder, "holderClass" to it.holderFqn, "field" to it.field, "mutations" to it.mutations, "restricted" to it.restricted) },
                "fields" to e.fields.map(::field),
                "constraints" to e.constraints.map { linkedMapOf("name" to it.name, "kind" to it.kind, "fields" to it.fields) },
            ).also { map ->
                if (e.extras.isNotEmpty()) map["extras"] = e.extras.map { x -> linkedMapOf("mutation" to x.mutation, "class" to x.fqn, "fields" to x.fields.map(::extraField)) }
            }
        },
        "enums" to m.enums.map { linkedMapOf("name" to it.name, "class" to it.fqn, "values" to it.values) },
        "json" to m.json.map { j ->
            linkedMapOf(
                "name" to j.name, "class" to j.fqn, "poly" to j.poly, "parent" to j.parent,
                "fields" to j.fields.map(::field),
                "subtypes" to j.subtypes.map { linkedMapOf("class" to it.fqn, "key" to it.key) },
            )
        },
        "errors" to m.errors.map { linkedMapOf("type" to it.type, "class" to it.fqn, "category" to it.category, "fields" to it.fields.map(::field)) },
        "actions" to m.actions.map { a ->
            linkedMapOf(
                "name" to a.name, "owner" to a.ownerFqn, "function" to a.function, "entity" to a.entity, "field" to a.field,
                "params" to a.params.map { linkedMapOf("name" to it.name, "type" to type(it.type)) },
                "result" to a.result?.let(::type),
            )
        },
        "connections" to m.connections.map { linkedMapOf("parent" to it.parent, "name" to it.name, "child" to it.child, "field" to it.field, "function" to it.function, "owner" to it.ownerFqn, "restricted" to it.restricted) },
        "references" to m.references.map { linkedMapOf("owner" to it.owner, "field" to it.field, "target" to it.target, "kind" to it.kind, "jsonPath" to it.jsonPath, "acyclic" to it.acyclic, "fk" to it.fkName) },
        "dispatchers" to m.dispatchers.map { linkedMapOf("root" to it.root, "handler" to it.handler, "subtypes" to it.subtypes) },
        "filterOperations" to m.filterOperations.map { linkedMapOf("class" to it.fqn, "name" to it.name, "filters" to it.filters, "valueType" to it.valueType) },
        "queries" to m.queries.map { linkedMapOf("entity" to it.entity, "name" to it.name) },
        "subscriptions" to m.subscriptions.map { linkedMapOf("entity" to it.entity, "name" to it.name) },
        "permissions" to Catalog.of(m).map { linkedMapOf("key" to it.key, "type" to it.type, "operation" to it.operation, "conditional" to it.conditional) },
        "operations" to operations,
    ).also {
        if (directives.definitions.isNotEmpty() || directives.applications.isNotEmpty()) {
            it["directives"] = linkedMapOf("definitions" to directives.definitions, "applications" to directives.applications.map { a -> linkedMapOf("target" to a.target, "directive" to a.directive) })
        }
        if (m.securityPredicates.isNotEmpty()) {
            it["securityPredicates"] = m.securityPredicates.map { p -> linkedMapOf("entity" to p.entity, "name" to p.name, "class" to p.fqn) }
        }
    }
}
