package ru.spliterash.core.gradle.analysis

/**
 * Builds the schema fragment of everything the KSP index describes: entity types, inputs, enums, polymorphic JSON,
 * connections, filters, orders, root queries and the mutations. The assembler then adds the result unions and the errors.
 */
internal object ApiSchemaBuilder {
    private val FRAGMENT_ENUMS = setOf("ru.spliterash.core.templates.TemplateStatus", "ru.spliterash.core.templates.TemplateDeleteMode")

    private val SCALARS = mapOf("STRING" to "String", "INT" to "Int", "LONG" to "Long", "DOUBLE" to "Float", "BOOLEAN" to "Boolean", "ID" to "ID", "INSTANT" to "Instant", "DURATION" to "Duration")
    private val BASE_FIELDS = setOf("id", "version", "createdAt", "updatedAt")
    private val PAGE_ARGS = "first: Int, after: String, last: Int, before: String, offset: Int, limit: Int"

    fun build(model: ApiModel): String {
        if (model.isEmpty) return ""
        val claims = LinkedHashMap<String, String>()
        val problems = ArrayList<String>()
        fun claim(name: String, owner: String) {
            val previous = claims.putIfAbsent(name, owner)
            if (previous != null && previous != owner) problems += "GraphQL type '$name' is produced by both $previous and $owner; rename one with the name attribute"
        }
        model.entities.forEach { claim(it.name, it.className) }
        // The types generated for an entity can clash with another entity of the same prefix (`Shop` sorts with `ShopOrder`).
        model.entities.forEach { e ->
            for (suffix in listOf("Order", "Filter", "Edge", "Connection")) claim(e.name + suffix, "the ${suffix.lowercase()} type of ${e.className}")
            if (e.meta == null) claim(e.name + "Event", "the event type of ${e.className}")
        }
        model.json.forEach { claim(it.name, it.className) }
        val inputJson = inputReachable(model)
        model.json.filter { it.name in inputJson }.forEach { claim(inputTypeName(it.name), it.className) }
        val filteredJson = model.entities.flatMap { it.fields }.filter { it.filterable }.map { it.type.name }.toSortedSet()
        filteredJson.forEach { claim(listFilterName(it), "the filter by an element of a list of $it") }
        for (e in model.entities) {
            if ("DELETE" in e.mutations) claim("Delete${e.name}Input", "the delete input of ${e.className}")
            if (e.meta?.mutations == true) {
                claim("Attach${e.name}Input", "the attach input of ${e.className}")
                claim("Detach${e.name}Input", "the detach input of ${e.className}")
            }
            if ("RESTORE" in e.mutations) claim("Restore${e.name}Input", "the restore input of ${e.className}")
            if (e.bulk) claim("BulkUpdate${e.name}Input", "the bulk update input of ${e.className}")
            if (e.bulk && e.templated != null) claim("BulkRevert${e.name}ToTemplateInput", "the bulk revert input of ${e.className}")
        }
        for (a in model.actions) actionInputName(a)?.let { claim(it, "the input of the action ${a.owner}.${a.function}") }
        model.enums.forEach { claim(it.name, it.className) }
        model.errors.forEach { claim(it.type, it.className) }
        model.entities.filter { it.principal }.takeIf { it.size > 1 }?.let { problems += "@Api(principal = true) marks the one entity of the caller, but it is on ${it.joinToString { e -> e.className }}" }
        if (problems.isNotEmpty()) throw SpCoreAnalysisException(problems.joinToString("\n"))

        val out = StringBuilder()
        val usedScalarWrappers = sortedSetOf<String>()
        out.append(BASE)
        if (model.entities.any { it.meta != null }) out.append("directive @meta(types: [String!]!) on OBJECT\n\n")
        if (model.entities.any { it.templated != null }) out.append("directive @templated(templates: [String!]!) on OBJECT\n\n")
        val outputJson = outputReachable(model)

        for (e in model.entities) out.append(entityType(e, model))
        for ((holder, metas) in model.entities.mapNotNull { e -> e.meta?.let { it.holder to e } }.groupBy({ it.first }, { it.second })) {
            out.append("union ${holder}Meta = ${metas.sortedBy { it.name }.joinToString(" | ") { it.name }}\n\n")
        }
        // The enums of sp-core-templates are declared by its schema fragment, which is there whether or not the application has a template.
        val declared = model.enums.filter { it.className !in FRAGMENT_ENUMS }
        for (e in declared) out.append("enum ${e.name} {\n").append(e.values.joinToString("") { "  $it\n" }).append("}\n\n")
        // An object that only an action takes as input must not produce `type FooInput` next to `input FooInput`; an object nobody uses stays an output type.
        for (j in model.json.filter { it.name in outputJson || it.name !in inputJson }) out.append(jsonOutput(j, model))
        for (j in model.json.filter { it.name in inputJson }) out.append(jsonInput(j, model))
        for (e in model.entities) {
            if ("CREATE" in e.mutations) out.append(inputType("Create${e.name}Input", e.fields.filter { it.input }, true, model, extras = e.extras.firstOrNull { it.mutation == "CREATE" }?.fields.orEmpty()))
            e.meta?.takeIf { it.mutations }?.let { m -> out.append(inputType("Attach${e.name}Input", e.fields.filter { it.input }, true, model, "  ${holderIdOf(m)}: ID! @ref(type: \"${m.holder}\")\n")) }
            if ("UPDATE" in e.mutations || e.meta?.mutations == true) out.append(inputType("Update${e.name}Input", e.fields.filter { it.input }, false, model, extras = e.extras.firstOrNull { it.mutation == "UPDATE" }?.fields.orEmpty()))
            if (e.meta == null) out.append(connectionTypes(e)).append(if (e.subscribe) eventType(e) else "").append(filterInput(e, model, model.entities.mapNotNull { it.meta?.takeIf { m -> m.holder == e.name } })).append(orderInput(e, model))
            else if (e.audited) out.append(historyType(e))
        }
        for (name in filteredJson) out.append("input ${listFilterName(name)} {\n  has: ${inputTypeName(name)}\n}\n\n")
        out.append(filterExtensions(model))
        for (e in declared) out.append("input ${e.name}Filter {\n  eq: ${e.name}\n  in: [${e.name}!]\n  isNull: Boolean\n}\n\n")
        if (model.entities.any { it.audited }) out.append("enum RevisionKind {\n  CREATED\n  DELETED\n  UPDATED\n}\n\n")
        if (model.entities.any { it.bulk }) out.append("input BulkItemInput {\n  id: ID!\n  expectedVersion: Int\n}\n\n")

        out.append(query(model)).append(mutation(model, usedScalarWrappers)).append(subscription(model))
        for (name in usedScalarWrappers) {
            out.append("type ${name}Value {\n  value: $name!\n}\n\n")
        }
        return out.toString()
    }

    private val BASE = """
        |scalar Instant
        |scalar Duration
        |scalar Long
        |
        |directive @input(required: Boolean) on FIELD_DEFINITION
        |directive @ref(type: String!) on INPUT_FIELD_DEFINITION | ARGUMENT_DEFINITION
        |directive @searchable(fields: [String!]!) on OBJECT
        |directive @restricted on FIELD_DEFINITION | INPUT_FIELD_DEFINITION
        |
        |interface Entity {
        |  id: ID!
        |  version: Int!
        |  createdAt: Instant!
        |  updatedAt: Instant!
        |}
        |
        |type PageInfo {
        |  hasNextPage: Boolean!
        |  hasPreviousPage: Boolean!
        |  startCursor: String
        |  endCursor: String
        |}
        |
        |type GrantedPermission {
        |  conditional: Boolean!
        |  key: String!
        |}
        |
        |type Me {
        |  id: ID
        |  permissions: [GrantedPermission!]!
        |  roles: [String!]!
        |}
        |
        |type Deleted {
        |  id: ID!
        |}
        |
        |enum SortDirection {
        |  ASC
        |  DESC
        |}
        |
        |enum ChangeKind {
        |  CREATED
        |  DELETED
        |  UPDATED
        |}
        |
        |type Violation {
        |  path: [String!]!
        |  code: String!
        |  message: String!
        |}
        |
        |type ReferenceGroup {
        |  type: String!
        |  field: String!
        |  "All references of the group, also the ones that are not in ids"
        |  count: Int!
        |  "One page of the ids, ordered; null when the caller may not read the type"
        |  ids: [ID!]
        |}
        |
        |type BulkItemFailure {
        |  id: ID!
        |  error: ApiError!
        |}
        |
        |input IdFilter { eq: ID, in: [ID!], isNull: Boolean }
        |input StringFilter { eq: String, in: [String!], lt: String, le: String, gt: String, ge: String, between: StringRange, like: String, startsWith: String, search: String, isNull: Boolean }
        |input IntFilter { eq: Int, in: [Int!], lt: Int, le: Int, gt: Int, ge: Int, between: IntRange, isNull: Boolean }
        |input LongFilter { eq: Long, in: [Long!], lt: Long, le: Long, gt: Long, ge: Long, between: LongRange, isNull: Boolean }
        |input FloatFilter { eq: Float, in: [Float!], lt: Float, le: Float, gt: Float, ge: Float, between: FloatRange, isNull: Boolean }
        |input BooleanFilter { eq: Boolean, isNull: Boolean }
        |input InstantFilter { eq: Instant, in: [Instant!], lt: Instant, le: Instant, gt: Instant, ge: Instant, between: InstantRange, isNull: Boolean }
        |input DurationFilter { eq: Duration, in: [Duration!], lt: Duration, le: Duration, gt: Duration, ge: Duration, between: DurationRange, isNull: Boolean }
        |input StringRange { from: String!, to: String! }
        |input IntRange { from: Int!, to: Int! }
        |input LongRange { from: Long!, to: Long! }
        |input FloatRange { from: Float!, to: Float! }
        |input InstantRange { from: Instant!, to: Instant! }
        |input DurationRange { from: Duration!, to: Duration! }
        |
        |""".trimMargin()

    private val FILTER_INPUTS = mapOf(
        "ID" to "IdFilter", "STRING" to "StringFilter", "INT" to "IntFilter", "LONG" to "LongFilter", "FLOAT" to "FloatFilter",
        "BOOLEAN" to "BooleanFilter", "INSTANT" to "InstantFilter", "DURATION" to "DurationFilter",
    )

    /** The custom filter operations the modules declared are fields of the shared filter inputs. */
    private fun filterExtensions(model: ApiModel): String {
        val byInput = sortedMapOf<String, MutableList<FilterOpM>>()
        for (op in model.filterOperations.sortedBy { it.name }) for (kind in op.filters) {
            if (kind == "ENUM") model.enums.forEach { byInput.getOrPut(it.name + "Filter") { ArrayList() } += op }
            else byInput.getOrPut(FILTER_INPUTS.getValue(kind)) { ArrayList() } += op
        }
        return byInput.entries.joinToString("") { (input, ops) -> "extend input $input {\n" + ops.joinToString("") { "  ${it.name}: ${it.valueType}\n" } + "}\n\n" }
    }

    private fun lower(s: String) = s.replaceFirstChar { it.lowercase() }
    private fun upper(s: String) = s.replaceFirstChar { it.uppercase() }

    private fun typeOut(t: TypeR): String {
        val base = SCALARS[t.kind] ?: t.name
        val core = if (t.list) "[$base!]" else base
        return core + if (t.nullable) "" else "!"
    }

    private fun typeIn(t: TypeR, optional: Boolean): String {
        val base = when (t.kind) {
            "ENTITY" -> "ID"
            "OBJECT", "POLY" -> inputTypeName(t.name)
            else -> SCALARS[t.kind] ?: t.name
        }
        val core = if (t.list) "[$base!]" else base
        return core + if (t.nullable || optional) "" else "!"
    }

    private fun entityType(e: EntityM, model: ApiModel): String {
        val b = StringBuilder()
        b.append("type ${e.name} implements Entity")
        if (e.template?.kind == "INSTANCE") b.append(" & TemplateInstance")
        e.templated?.let { t -> b.append(" @templated(templates: [${t.templates.joinToString { "\"$it\"" }}])") }
        val metas = model.entities.filter { it.meta?.holder == e.name }.sortedBy { it.name }
        if (metas.isNotEmpty()) b.append(" @meta(types: [${metas.joinToString { "\"${it.name}\"" }}])")
        if (e.searchable.isNotEmpty()) b.append(" @searchable(fields: [${e.searchable.joinToString { "\"$it\"" }}])")
        b.append(" {\n")
        for (f in e.fields.sortedBy { it.name }) {
            if (f.type.kind == "ENTITY" && model.entity(f.type.name) == null) continue
            // A reference or a read-restricted field may be refused for one caller, so the refusal must not null its parent.
            b.append("  ${f.name}: ${typeOut(f.type).let { if (f.type.kind == "ENTITY" || f.restrictedRead) it.removeSuffix("!") else it }}")
            if (f.input) b.append(" @input(required: ${f.required && !f.type.nullable})")
            if (f.restrictedRead) b.append(" @restricted")
            b.append("\n")
        }
        for (c in model.connections.filter { it.parent == e.name }) {
            b.append("  ${c.name}(${connectionArgs(c.child)}): ${c.child}Connection\n")
            if (c.field != null && model.entity(c.child)?.let { it.audited && it.meta == null } == true) {
                b.append("  ${c.name}History(offset: Int, limit: Int): [${c.child}HistoryEntry!]!\n")
            }
        }
        if (e.templated != null) b.append("  templateLink: TemplateLink\n")
        for (m in metas) b.append("  ${m.meta!!.field}: ${m.name}\n")
        if (metas.isNotEmpty()) b.append("  metas: [${e.name}Meta!]!\n")
        // A meta is read through its holder, so it has no permissions of its own.
        if (e.meta == null) b.append("  availablePermissions(filter: [String!]): [String!]!\n")
        if (e.audited) b.append("  history(offset: Int, limit: Int): [${e.name}HistoryEntry!]!\n")
        return b.append("}\n\n").toString() + if (e.audited && e.meta == null) historyType(e) else ""
    }

    private fun historyType(e: EntityM) =
        "type ${e.name}HistoryEntry {\n  authorId: ID\n  changeGroupId: ID!\n  changedFields: [String!]!\n  kind: RevisionKind!\n  occurredAt: Instant!\n  requestId: String\n  revision: Long!\n  snapshot: ${e.name}!\n  version: Int\n}\n\n"

    private fun connectionArgs(child: String) = "filter: ${child}Filter, orderBy: [${child}Order!], $PAGE_ARGS"

    private fun jsonOutput(j: JsonM, model: ApiModel): String {
        if (j.poly) return "union ${j.name} = ${j.subtypes.joinToString(" | ") { s -> model.json.first { it.className == s.first }.name }}\n\n"
        val lines = j.fields.map { "${it.name}: ${typeOut(it.type)}" } +
            // Nullable: the reader may have no right to the entity itself, and the history keeps ids of deleted ones.
            j.fields.filter { it.refField != null }.map { "${it.refField}: " + if (it.type.list) "[${it.refTarget}!]" else it.refTarget }
        return lines.sorted().joinToString("", "type ${j.name} {\n", "}\n\n") { "  $it\n" }
    }

    private fun jsonInput(j: JsonM, model: ApiModel): String {
        val b = StringBuilder("input ${inputTypeName(j.name)}")
        if (j.poly) {
            b.append(" @oneOf {\n")
            for ((cls, key) in j.subtypes.sortedBy { it.second }) {
                val sub = model.json.first { it.className == cls }
                b.append("  $key: ${inputTypeName(sub.name)}\n")
            }
            return b.append("}\n\n").toString()
        }
        b.append(" {\n")
        for (line in jsonInputFields(j)) b.append("  $line\n")
        return b.append("}\n\n").toString()
    }

    private fun jsonInputFields(j: JsonM) = j.fields.sortedBy { it.name }.map { f ->
        "${f.name}: ${typeIn(f.type, false)}" + if (f.refTarget != null) " @ref(type: \"${f.refTarget}\")" else ""
    }

    /** `FooInput` stays `FooInput`: a class named like an input does not become `FooInputInput`. */
    private fun inputTypeName(name: String) = if (name.endsWith("Input")) name else name + "Input"

    private fun listFilterName(name: String) = name + "ListFilter"

    private fun holderIdOf(m: MetaM) = lower(m.holder) + "Id"

    /** The input of a mutation of an action: none for a global action without parameters or with one `input` object (that object is the input). */
    private fun actionInputName(a: ActionM): String? = when {
        a.entity != null -> inputTypeName(upper(a.field ?: (a.name + a.entity)))
        a.params.isEmpty() || a.directInput != null -> null
        else -> inputTypeName(upper(a.name))
    }

    /** JSON types of the output: the ones an entity or an error has as a field or an action returns, and what they contain. */
    private fun outputReachable(model: ApiModel): Set<String> {
        val seen = LinkedHashSet<String>()
        fun visit(t: TypeR) {
            if (t.kind != "OBJECT" && t.kind != "POLY") return
            if (!seen.add(t.name)) return
            val j = model.json.firstOrNull { it.name == t.name } ?: return
            if (j.poly) j.subtypes.forEach { s -> model.json.firstOrNull { it.className == s.first }?.let { visit(TypeR("OBJECT", it.name, false, false)) } }
            else j.fields.forEach { visit(it.type) }
        }
        model.entities.forEach { e -> e.fields.forEach { visit(it.type) } }
        model.errors.forEach { e -> e.fields.forEach { visit(it.type) } }
        model.actions.forEach { a -> a.result?.let(::visit) }
        return seen
    }

    /** JSON types that an input has to name: the ones reachable from an @Input field. */
    private fun inputReachable(model: ApiModel): Set<String> {
        val seen = LinkedHashSet<String>()
        fun visit(t: TypeR) {
            if (t.kind != "OBJECT" && t.kind != "POLY") return
            if (!seen.add(t.name)) return
            val j = model.json.firstOrNull { it.name == t.name } ?: return
            if (j.poly) j.subtypes.forEach { s -> model.json.firstOrNull { it.className == s.first }?.let { visit(TypeR("OBJECT", it.name, false, false)) } }
            else j.fields.forEach { visit(it.type) }
        }
        model.entities.filter { "CREATE" in it.mutations || "UPDATE" in it.mutations || it.meta?.mutations == true }.forEach { e -> e.fields.filter { it.input }.forEach { visit(it.type) } }
        model.entities.forEach { e -> e.extras.flatMap { it.fields }.forEach { visit(it.type) } }
        model.entities.forEach { e -> e.fields.filter { it.filterable }.forEach { visit(it.type) } }
        // The object that is flattened into the input of an entity action has no input of its own, but its fields do.
        model.actions.forEach { a ->
            val flat = a.directInput.takeIf { a.entity != null }
            if (flat == null) a.params.forEach { visit(it.second) } else model.json.firstOrNull { it.name == flat.name }?.fields?.forEach { visit(it.type) }
        }
        return seen
    }

    private fun inputType(name: String, fields: List<FieldM>, create: Boolean, model: ApiModel, leading: String = "", extras: List<ExtraFieldM> = emptyList()): String {
        val entries = ArrayList<Pair<String, String>>()
        for (f in fields) {
            val field = if (f.type.kind == "ENTITY") f.name + "Id" else f.name
            val optional = !create || !f.required
            val line = buildString {
                append("  $field: ${typeIn(f.type, optional)}")
                if (f.type.kind == "ENTITY") append(" @ref(type: \"${f.type.name}\")")
                if (f.restrictedWrite) append(" @restricted")
                append("\n")
            }
            entries += field to line
        }
        for (f in extras) {
            val line = buildString {
                append("  ${f.name}: ${typeIn(f.type, !f.required)}")
                if (f.refTarget != null) append(" @ref(type: \"${f.refTarget}\")")
                if (f.restrictedWrite) append(" @restricted")
                append("\n")
            }
            entries += f.name to line
        }
        val b = StringBuilder("input $name {\n").append(leading)
        entries.sortedBy { it.first }.forEach { b.append(it.second) }
        return b.append("}\n\n").toString()
    }

    private fun connectionTypes(e: EntityM): String =
        "type ${e.name}Edge {\n  cursor: String!\n  node: ${e.name}!\n}\n\n" +
            "type ${e.name}Connection {\n  edges: [${e.name}Edge!]!\n  nodes: [${e.name}!]!\n  pageInfo: PageInfo!\n  totalCount: Int!\n}\n\n"

    private fun eventType(e: EntityM): String =
        "type ${e.name}Event {\n  entity: ${e.name}\n  id: ID!\n  kind: ChangeKind!\n  occurredAt: Instant!\n  version: Int\n}\n\n"

    private fun filterable(e: EntityM, model: ApiModel) = e.fields.filter { f ->
        !f.type.list && f.type.kind != "OBJECT" && f.type.kind != "POLY" && (f.type.kind != "ENTITY" || model.entity(f.type.name) != null)
    }.sortedBy { it.name }

    private fun filterInput(e: EntityM, model: ApiModel, metas: List<MetaM> = emptyList()): String {
        val b = StringBuilder("input ${e.name}Filter {\n  and: [${e.name}Filter!]\n  or: [${e.name}Filter!]\n  not: ${e.name}Filter\n")
        for (m in metas) b.append("  has${m.field.replaceFirstChar { it.uppercase() }}: Boolean\n")
        for (f in (filterable(e, model) + e.fields.filter { it.filterable }).sortedBy { it.name }) {
            val type = when (f.type.kind) {
                "OBJECT" -> listFilterName(f.type.name)
                "ENTITY" -> f.type.name + "Filter"
                "ENUM" -> f.type.name + "Filter"
                else -> (SCALARS[f.type.kind] ?: "String").let { if (it == "ID") "Id" else it } + "Filter"
            }
            b.append("  ${f.name}: $type\n")
        }
        return b.append("}\n\n").toString()
    }

    private fun orderInput(e: EntityM, model: ApiModel): String {
        val b = StringBuilder("input ${e.name}Order @oneOf {\n")
        for (f in filterable(e, model)) b.append("  ${f.name}: ${if (f.type.kind == "ENTITY") f.type.name + "Order" else "SortDirection"}\n")
        return b.append("}\n\n").toString()
    }

    private val SCHEDULED_OPERATION = """
        |enum ScheduledOperationStatus {
        |  CANCELLED
        |  FAILED
        |  PENDING
        |  RUNNING
        |  SUCCEEDED
        |}
        |
        |type ScheduledOperation implements Entity {
        |  createdAt: Instant!
        |  document: String!
        |  errorCode: String
        |  errorMessage: String
        |  finishedAt: Instant
        |  id: ID!
        |  runAt: Instant!
        |  status: ScheduledOperationStatus!
        |  updatedAt: Instant!
        |  variables: String
        |  version: Int!
        |}
        |
        |input CancelScheduledOperationInput {
        |  expectedVersion: Int
        |  id: ID!
        |}
        |
        |input ScheduleOperationInput {
        |  document: String!
        |  runAt: Instant!
        |  variables: String
        |}
        |
        |union CancelScheduledOperationResult = ScheduledOperation | NotFound | VersionConflict | ValidationFailed
        |
        |union ScheduleOperationResult = ScheduledOperation | ValidationFailed
        |
        """.trimMargin() + "\n"

    /** The id of the parent in a root copy of a connection; the caller's own record is the default where the parent is the entity of the caller. */
    private fun parentArg(c: ConnM, model: ApiModel) = "${lower(c.parent)}Id: ID" + if (model.entity(c.parent)?.principal == true) "" else "!"

    /** The subscriptions of the entities marked `subscribe` (`on<Entity>`, and `on<Parent><Connection>` for the children of one record) plus any custom `@ApiSubscription` fields. */
    private fun subscription(model: ApiModel): String {
        val generated = model.entities.filter { it.subscribe }.sortedBy { it.name }.flatMap { e ->
            listOf("  on${e.name}(filter: ${e.name}Filter, kinds: [ChangeKind!]): ${e.name}Event!\n") + model.connections.filter { it.child == e.name && it.function == null }
                .map { c -> "  on${c.parent}${upper(c.name)}(${parentArg(c, model)}, filter: ${e.name}Filter, kinds: [ChangeKind!]): ${e.name}Event!\n" }.sorted()
        }
        val custom = model.subscriptions.sortedBy { it.name }.map { "  ${it.name}: ${it.entity}!\n" }
        val lines = generated + custom
        if (lines.isEmpty()) return ""
        return "type Subscription {\n" + lines.joinToString("") + "}\n\n"
    }

    private fun query(model: ApiModel): String {
        val b = StringBuilder("type Query {\n")
        for (e in model.entities.filter { it.meta == null }) {
            b.append("  ${lower(e.name)}(id: ID!): ${e.name}\n")
            b.append("  ${e.plural}(${connectionArgs(e.name)}): ${e.name}Connection!\n")
            if (e.audited) b.append("  ${lower(e.name)}History(id: ID, offset: Int, limit: Int): [${e.name}HistoryEntry!]!\n")
        }
        for (c in model.connections) {
            b.append("  ${lower(c.parent)}${upper(c.name)}(${parentArg(c, model)}, ${connectionArgs(c.child)}): ${c.child}Connection!\n")
        }
        b.append("  me: Me!\n")
        if (model.entities.isNotEmpty()) b.append("  whereUsed(type: EntityType!, id: ID!, offset: Int, limit: Int): [ReferenceGroup!]!\n")
        val searchable = model.entities.filter { it.searchable.isNotEmpty() }.map { it.name }.sorted()
        if (searchable.isNotEmpty()) b.append("  search(query: String!, types: [SearchableType!], first: Int = 20): [SearchHit!]!\n")
        b.append("}\n\n")
        if (model.entities.isNotEmpty()) b.append("enum EntityType {\n" + model.entities.map { it.name }.sorted().joinToString("") { "  $it\n" } + "}\n\n")
        if (searchable.isNotEmpty()) {
            b.append("enum SearchableType {\n" + searchable.joinToString("") { "  $it\n" } + "}\n\n")
            b.append("type SearchHit {\n  entity: Entity!\n  id: ID!\n  score: Float!\n  title: String!\n  type: SearchableType!\n}\n\n")
        }
        return b.toString()
    }

    private fun scalarWrapper(t: TypeR, wrappers: MutableSet<String>): String {
        val base = SCALARS[t.kind] ?: t.name
        wrappers += base
        return base + "Value!"
    }

    private fun resultType(t: TypeR?, entity: String?, wrappers: MutableSet<String>): String = when {
        t == null -> if (entity != null) "$entity!" else { wrappers += "Boolean"; "BooleanValue!" }
        t.kind == "ENTITY" || t.kind == "OBJECT" -> t.name + "!"
        t.kind == "ENUM" -> { wrappers += t.name; t.name + "Value!" }
        else -> scalarWrapper(t, wrappers)
    }

    private fun mutation(model: ApiModel, wrappers: MutableSet<String>): String {
        val b = StringBuilder()
        val fields = StringBuilder()
        for (e in model.entities) {
            if ("CREATE" in e.mutations) fields.append("  create${e.name}(input: Create${e.name}Input!): ${e.name}!\n")
            if ("UPDATE" in e.mutations) fields.append("  update${e.name}(id: ID!, expectedVersion: Int, input: Update${e.name}Input!): ${e.name}!\n")
            if ("DELETE" in e.mutations) {
                fields.append("  delete${e.name}(input: Delete${e.name}Input!): Deleted!\n")
                val deleteExtras = e.extras.firstOrNull { it.mutation == "DELETE" }?.fields.orEmpty()
                val members = buildList {
                    add("expectedVersion" to "  expectedVersion: Int\n")
                    add("id" to "  id: ID!\n")
                    for (f in deleteExtras) {
                        add(
                            f.name to buildString {
                                append("  ${f.name}: ${typeIn(f.type, !f.required)}")
                                if (f.refTarget != null) append(" @ref(type: \"${f.refTarget}\")")
                                if (f.restrictedWrite) append(" @restricted")
                                append("\n")
                            },
                        )
                    }
                }.sortedBy { it.first }
                b.append("input Delete${e.name}Input {\n")
                members.forEach { b.append(it.second) }
                b.append("}\n\n")
            }
            if ("RESTORE" in e.mutations) {
                fields.append("  restore${e.name}(input: Restore${e.name}Input!): ${e.name}!\n")
                b.append("input Restore${e.name}Input {\n  expectedVersion: Int\n  id: ID!\n  revision: Long!\n}\n\n")
            }
            e.meta?.takeIf { it.mutations }?.let { m ->
                val holderId = holderIdOf(m)
                fields.append("  attach${e.name}(input: Attach${e.name}Input!): ${e.name}!\n")
                fields.append("  update${e.name}($holderId: ID!, expectedVersion: Int, input: Update${e.name}Input!): ${e.name}!\n")
                fields.append("  detach${e.name}(input: Detach${e.name}Input!): ${m.holder}!\n")
                b.append("input Detach${e.name}Input {\n  expectedVersion: Int\n  $holderId: ID! @ref(type: \"${m.holder}\")\n}\n\n")
            }
            if (e.bulk) {
                fields.append("  bulkUpdate${e.name}(input: BulkUpdate${e.name}Input!): ${e.name}BulkUpdated!\n")
                b.append("input BulkUpdate${e.name}Input {\n  items: [BulkItemInput!]!\n  patch: Update${e.name}Input!\n}\n\n")
                b.append("type ${e.name}BulkUpdated {\n  items: [${e.name}!]!\n}\n\n")
                if (e.templated != null) {
                    fields.append("  bulkRevert${e.name}ToTemplate(input: BulkRevert${e.name}ToTemplateInput!): ${e.name}BulkUpdated!\n")
                    b.append("input BulkRevert${e.name}ToTemplateInput {\n  fields: [String!]\n  items: [BulkItemInput!]!\n}\n\n")
                }
            }
        }
        for (a in model.actions) {
            val result = resultType(a.result, a.entity, wrappers)
            val field = a.field ?: if (a.entity != null) a.name + a.entity else a.name
            val direct = a.directInput
            val inputName = actionInputName(a)
            if (inputName == null) {
                fields.append("  $field${if (direct != null) "(input: ${typeIn(direct, false)})" else ""}: $result\n")
                continue
            }
            fields.append("  $field(input: $inputName!): $result\n")
            // The object `input` of an entity action is flattened next to the id: the client never writes `input: { input: ... }`.
            val members = (if (a.entity != null) listOf("id: ID!", "expectedVersion: Int") else emptyList()) +
                if (a.entity != null && direct != null) jsonInputFields(model.json.first { it.name == direct.name }) else a.params.map { (n, t) -> n + ": " + typeIn(t, false) }
            b.append("input $inputName {\n").append(members.sorted().joinToString("") { "  $it\n" }).append("}\n\n")
        }
        if (model.restorable) {
            fields.append("  ${EntryPoints.ROLLBACK}(input: RollbackChangeGroupInput!): ChangeGroupRollback!\n")
            b.append("input RollbackChangeGroupInput {\n  changeGroupId: ID!\n}\n\ntype ChangeGroupRollback {\n  \"how many records were put back, deleted or created again\"\n  affected: Int!\n}\n\n")
        }
        if (model.entities.any { "UPDATE" in it.mutations || "DELETE" in it.mutations || it.bulk }) {
            fields.append("  cancelScheduledOperation(input: CancelScheduledOperationInput!): CancelScheduledOperationResult!\n")
            fields.append("  scheduleOperation(input: ScheduleOperationInput!): ScheduleOperationResult!\n")
            b.append(SCHEDULED_OPERATION)
        }
        if (fields.isNotEmpty()) b.append("type Mutation {\n").append(fields).append("}\n\n")
        return b.toString()
    }
}
