package ru.spliterash.core.ksp

import com.google.devtools.ksp.getAllSuperTypes
import com.google.devtools.ksp.getDeclaredFunctions
import com.google.devtools.ksp.getDeclaredProperties
import com.google.devtools.ksp.isPublic
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSValueParameter
import com.google.devtools.ksp.symbol.Modifier
import ru.spliterash.core.annotations.ConstraintNames

/** Reads the declarations of a module into a [ModuleModel], checking the rules of the API (design, section 1). */
class Extractor(private val resolver: Resolver, private val logger: KSPLogger) {
    private val enums = LinkedHashMap<String, EnumModel>()
    private val json = LinkedHashMap<String, JsonModel>()
    private val entityNames = HashMap<String, String>()
    private val errors = ArrayList<String>()

    private fun fail(where: Any, message: String): Nothing = throw ApiModelException("$where: $message")

    fun extract(): ModuleModel {
        val apiClasses = (resolver.getSymbolsWithAnnotation(P + "Api") + resolver.getSymbolsWithAnnotation(P + "Meta")).filterIsInstance<KSClassDeclaration>()
            .distinctBy { it.qualifiedName!!.asString() }.sortedBy { it.qualifiedName!!.asString() }.toList()
        // Names first: references between entities are resolved by name.
        for (c in apiClasses) entityNames[c.qualifiedName!!.asString()] = apiName(c)
        val allEntities = resolver.getSymbolsWithAnnotation(ENTITY).filterIsInstance<KSClassDeclaration>().toList()
        val templates = templateDecls()
        for (t in templates) {
            entityNames[t.instanceFqn] = t.name + "TemplateInstance"
            entityNames[t.settingsEntityFqn] = t.name + "TemplateSettings"
        }

        val baseEntities = apiClasses.map { entity(it) }.map { e -> e.templated?.let { l -> e.copy(templated = l.copy(templates = templates.filter { e.fqn in it.generates }.map { it.name }.sorted())) } ?: e } +
            templates.flatMap { syntheticEntities(it) }
        checkMetas(baseEntities)
        val extrasByEntity = extractExtras(baseEntities)
        val entities = baseEntities.map { e -> extrasByEntity[e.fqn]?.let { e.copy(extras = it) } ?: e }
        val securityPredicates = extractSecurityPredicates(entities)
        val actions = actions() + templateActions(templates, entities)
        val connections = connections(apiClasses, entities) + templateConnections(templates, entities)
        val references = references(entities, allEntities)
        val referenced = references.map { it.target }.toSet()
        return ModuleModel(
            entities = entities.map { it.copy(referenced = it.name in referenced) },
            enums = enums.values.sortedBy { it.name },
            json = json.values.sortedBy { it.name },
            errors = errorModels(),
            actions = actions,
            connections = connections,
            references = references,
            dispatchers = dispatchers(),
            filterOperations = filterOperations(),
            queries = namedRoots("ApiQuery"),
            subscriptions = namedRoots("ApiSubscription"),
            templates = templates.map { it.model },
            securityPredicates = securityPredicates,
        )
    }

    // ---- templates

    private class TemplateDecl(val model: TemplateModel, val params: KSClassDeclaration, val settings: KSClassDeclaration) {
        val name get() = model.name
        val generates get() = model.generates
        val pkg get() = model.fqn.substringBeforeLast('.', "")
        private val prefix get() = if (pkg.isEmpty()) "" else "$pkg."
        val instanceFqn get() = prefix + name + "TemplateInstance"
        val settingsEntityFqn get() = prefix + name + "TemplateSettings"
    }

    private fun templateDecls(): List<TemplateDecl> {
        val decls = resolver.getSymbolsWithAnnotation(P + "Template").filterIsInstance<KSClassDeclaration>()
            .sortedBy { it.qualifiedName!!.asString() }.map { c ->
                val fqn = c.qualifiedName!!.asString()
                val annotation = c.annotation("Template")!!
                val definition = c.getAllSuperTypes().firstOrNull { it.declaration.qualifiedName?.asString() == TEMPLATE_DEFINITION }
                    ?: fail(fqn, "a @Template class must implement TemplateDefinition<Params, Settings>")
                fun argument(i: Int) = definition.arguments.getOrNull(i)?.type?.resolve()?.declaration as? KSClassDeclaration ?: fail(fqn, "TemplateDefinition needs its parameters and settings classes")
                val params = argument(0)
                val settings = argument(1)
                for (data in listOf(params, settings)) if (Modifier.DATA !in data.modifiers) fail(fqn, "${data.qualifiedName!!.asString()} must be a data class: parameters and settings are stored as JSON")
                val name = annotation.string("name").ifEmpty { fail(fqn, "@Template needs a name") }
                val generates = (annotation.arg("generates") as? List<*>).orEmpty().mapNotNull { (it as? KSType)?.declaration as? KSClassDeclaration }
                if (generates.isEmpty()) fail(fqn, "@Template($name) generates nothing")
                for (g in generates) if (!g.hasAnnotation(P + "Templated")) fail(fqn, "template $name generates ${g.qualifiedName!!.asString()}, which is not marked @Templated")
                for (g in generates) if (!g.hasAnnotation(P + "Api")) fail(fqn, "template $name generates ${g.qualifiedName!!.asString()}, which is not an @Api entity")
                val revision = (annotation.arg("revision") as? Int) ?: 1
                TemplateDecl(TemplateModel(name, revision, fqn, params.qualifiedName!!.asString(), settings.qualifiedName!!.asString(), generates.map { it.qualifiedName!!.asString() }), params, settings)
            }.toList()
        decls.groupBy { it.name }.filterValues { it.size > 1 }.forEach { (n, v) -> fail(n, "the template name is used by ${v.joinToString { it.model.fqn }}") }
        return decls
    }

    private fun syntheticEntities(t: TemplateDecl): List<EntityModel> {
        val paramsJson = jsonModel(t.params, null, t.name + "TemplateParams")
        val settingsJson = jsonModel(t.settings, null, t.name + "TemplateSettingsData")
        enums.getOrPut(TEMPLATE_STATUS) { EnumModel(TEMPLATE_STATUS, "TemplateStatus", listOf("NEVER_APPLIED", "UP_TO_DATE", "STALE")) }
        enums.getOrPut(TEMPLATE_DELETE_MODE) { EnumModel(TEMPLATE_DELETE_MODE, "TemplateDeleteMode", listOf("UNLINK", "DELETE_GENERATED")) }
        fun scalar(kind: Kind, name: String, fqn: String, nullable: Boolean = false, list: Boolean = false) = TypeRef(kind, name, fqn, list, nullable)
        // What BaseEntity brings: the API type of every entity has these.
        val common = listOf(
            FieldModel("createdAt", scalar(Kind.INSTANT, "Instant", "java.time.Instant")),
            FieldModel("id", scalar(Kind.ID, "ID", "java.util.UUID")),
            FieldModel("template", scalar(Kind.STRING, "String", "kotlin.String")),
            FieldModel("updatedAt", scalar(Kind.INSTANT, "Instant", "java.time.Instant")),
            FieldModel("version", scalar(Kind.INT, "Int", "kotlin.Int")),
        )
        val instance = EntityModel(
            fqn = t.instanceFqn, name = t.name + "TemplateInstance", plural = t.name.replaceFirstChar { it.lowercase() } + "TemplateInstances",
            table = "template_instance", mutations = listOf("CREATE", "UPDATE"), bulk = false, searchable = emptyList(),
            fields = listOf(
                FieldModel("appliedAt", scalar(Kind.INSTANT, "Instant", "java.time.Instant", nullable = true)),
                FieldModel("appliedRevision", scalar(Kind.INT, "Int", "kotlin.Int", nullable = true)),
                FieldModel("excludedKeys", scalar(Kind.STRING, "String", "kotlin.String", list = true)),
                FieldModel("params", scalar(Kind.OBJECT, paramsJson.name, paramsJson.fqn), input = true, required = true),
                FieldModel("status", scalar(Kind.ENUM, "TemplateStatus", TEMPLATE_STATUS)),
            ).let { (common + it).sortedBy { f -> f.name } },
            constraints = emptyList(), rules = t.instanceFqn + "Rules", hooks = t.instanceFqn + "Hooks", referenced = false, audited = true,
            template = TemplateEntityModel("INSTANCE", t.name),
        )
        val settings = EntityModel(
            fqn = t.settingsEntityFqn, name = t.name + "TemplateSettings", plural = t.name.replaceFirstChar { it.lowercase() } + "TemplateSettingsList",
            table = "template_settings", mutations = listOf("UPDATE"), bulk = false, searchable = emptyList(),
            fields = (common + FieldModel("settings", scalar(Kind.OBJECT, settingsJson.name, settingsJson.fqn), input = true, required = true)).sortedBy { it.name },
            constraints = listOf(ConstraintModel(ConstraintNames.inlineUnique("template_settings", listOf("template")), "DB", emptyList())), rules = t.settingsEntityFqn + "Rules", hooks = t.settingsEntityFqn + "Hooks", referenced = false, audited = true,
            template = TemplateEntityModel("SETTINGS", t.name),
        )
        return listOf(instance, settings)
    }

    /** `delete<Template>TemplateInstance(id, expectedVersion, mode)` and the actions of every templated entity. */
    private fun templateActions(templates: List<TemplateDecl>, entities: List<EntityModel>): List<ActionModel> {
        val out = ArrayList<ActionModel>()
        fun string(nullable: Boolean, list: Boolean = false) = TypeRef(Kind.STRING, "String", "kotlin.String", list, nullable)
        for (t in templates) {
            val owner = t.instanceFqn + "Actions"
            out += ActionModel(owner.substringAfterLast('.'), owner, "delete", "delete", t.name + "TemplateInstance", listOf(ActionParam("mode", TypeRef(Kind.ENUM, "TemplateDeleteMode", TEMPLATE_DELETE_MODE, false, false))), null)
        }
        for (e in entities.filter { it.templated != null }) {
            val owner = e.fqn + "Templated"
            val short = owner.substringAfterLast('.')
            out += ActionModel(short, owner, "revertToTemplate", "revertToTemplate", e.name, listOf(ActionParam("fields", string(nullable = true, list = true))), null, "revert${e.name}ToTemplate")
            out += ActionModel(short, owner, "unlinkFromTemplate", "unlinkFromTemplate", e.name, emptyList(), null, "unlink${e.name}FromTemplate")
            out += ActionModel(short, owner, "pushOverrideToTemplate", "pushOverrideToTemplate", e.name, listOf(ActionParam("field", string(nullable = false))), null, "push${e.name}OverrideToTemplate")
        }
        return out
    }

    /** `generated<Type>s` on every instance: the entities the template made, paged by the runtime. */
    private fun templateConnections(templates: List<TemplateDecl>, entities: List<EntityModel>): List<ConnectionModel> =
        templates.flatMap { t ->
            t.generates.mapNotNull { g -> entities.firstOrNull { it.fqn == g } }.map { e ->
                ConnectionModel(t.name + "TemplateInstance", "generated" + e.plural.replaceFirstChar { it.uppercase() }, e.name, null, "generated", null)
            }
        }

    /** The `@ApiQuery` / `@ApiSubscription` declarations on classes and functions, also when Kotlin wrapped repeated ones in their container. */
    private fun namedRoots(short: String): List<NamedRootModel> {
        val result = ArrayList<NamedRootModel>()
        fun read(a: KSAnnotation, where: String, defaultName: String?) {
            if (a.annotationType.resolve().declaration.qualifiedName?.asString() == P + short) {
                val entity = a.klass("entity") ?: fail(where, "@$short needs an entity")
                val name = entityNames[entity] ?: fail(where, "@$short($entity): the class is not an @Api entity")
                val field = a.string("name").ifEmpty { defaultName ?: fail(where, "@$short on a class needs a name") }
                result += NamedRootModel(name, field)
            } else {
                @Suppress("UNCHECKED_CAST")
                ((a.arg("value") as? List<KSAnnotation>).orEmpty()).forEach { read(it, where, defaultName) }
            }
        }
        fun visit(c: KSClassDeclaration) {
            c.annotations.filter { it.shortName.asString() == short || it.shortName.asString() == "Container" }.forEach { read(it, c.qualifiedName!!.asString(), null) }
            c.getDeclaredFunctions().forEach { f ->
                val fnName = f.simpleName.asString()
                f.annotations.filter { it.shortName.asString() == short || it.shortName.asString() == "Container" }
                    .forEach { read(it, "${c.qualifiedName!!.asString()}.$fnName", fnName) }
            }
            c.declarations.filterIsInstance<KSClassDeclaration>().forEach(::visit)
        }
        resolver.getAllFiles().flatMap { it.declarations }.filterIsInstance<KSClassDeclaration>().forEach(::visit)
        return result.distinct().sortedWith(compareBy({ it.entity }, { it.name }))
    }

    private fun apiName(c: KSClassDeclaration): String {
        val explicit = c.annotation("Api")?.string("name").orEmpty()
        return explicit.ifEmpty { c.simpleName.asString() }
    }

    // ---- entities

    private fun entity(c: KSClassDeclaration): EntityModel {
        val fqn = c.qualifiedName!!.asString()
        if (!c.hasAnnotation(ENTITY)) fail(fqn, "@Api and @Meta need a JPA @Entity")
        if (c.getAllSuperTypes().none { it.declaration.qualifiedName?.asString() == BASE_ENTITY }) {
            fail(fqn, "an @Api entity must extend ru.spliterash.core.data.entity.BaseEntity (id, version and times are part of the Entity interface)")
        }
        val api = c.annotation("Api")
        val metaAnnotation = c.annotation("Meta")
        if (api != null && metaAnnotation != null) fail(fqn, "@Api and @Meta cannot be combined: a meta is exposed through its holder")
        val mutations = api?.enumNames("mutations").orEmpty()
        val bulk = api?.boolean("bulk") ?: false
        if (bulk && "UPDATE" !in mutations) fail(fqn, "@Api(bulk = true) needs ApiMutation.UPDATE")
        if ("RESTORE" in mutations) {
            if (!c.hasAnnotation("org.hibernate.envers.Audited")) fail(fqn, "ApiMutation.RESTORE needs a history: mark the entity @Audited")
            if ("CREATE" !in mutations && "UPDATE" !in mutations) fail(fqn, "ApiMutation.RESTORE updates a record or creates a deleted one again: it needs ApiMutation.UPDATE or CREATE")
            listOf("CreateHooks", "UpdateHooks").firstNotNullOfOrNull { implementor(P + it, fqn) }?.let { fail(fqn, "ApiMutation.RESTORE has no input to give to ${it.qualifiedName!!.asString()}: use CrudHooks") }
        }
        checkInputs(fqn, c)
        val templatedAnnotation = c.hasAnnotation(P + "Templated")
        if (templatedAnnotation && api == null) fail(fqn, "@Templated belongs on an @Api entity")
        val linkProperty = if (!templatedAnnotation) null else c.persistentProperties().filter { it.type.resolve().declaration.qualifiedName?.asString() == TEMPLATE_LINK }.singleOrNull()
            ?: fail(fqn, "a @Templated entity needs one property of type TemplateLink: @Embedded var templateLink = TemplateLink()")
        val stateHolder = c.getAllSuperTypes().any { it.declaration.qualifiedName?.asString() == STATE_HOLDER }
        // The state, its entry time and its deadline are changed only by the machine, so they are never part of an input.
        // The holder of a meta is the owner of its field, not a field of the meta type.
        val fields = c.persistentProperties().filter { (metaAnnotation == null || it.simpleName.asString() != "holder") && it != linkProperty }.map { fieldOf(fqn, tableName(c), it) }.map { if (stateHolder && it.name in STATE_FIELDS) it.copy(input = false) else it }
        fields.forEach { f -> if (f.input && f.type.kind == Kind.ENTITY && f.type.list) fail("$fqn.${f.name}", "a list of entities cannot be an @Input") }
        val name = apiName(c)
        val declaredProps = c.getAllSuperTypesDeclarations().flatMap { it.getDeclaredProperties() }.distinctBy { it.simpleName.asString() }.toList()
        val searchableProps = declaredProps.filter { it.hasAnnotation(P + "Searchable") }
        val titleProps = searchableProps.filter { it.annotation("Searchable")!!.boolean("title") }
        if (titleProps.size > 1) fail(fqn, "at most one @Searchable property can have title = true")
        val searchable = (titleProps + searchableProps.filter { it !in titleProps }).map { p ->
            val propName = p.simpleName.asString()
            if (fields.none { it.name == propName && it.type.kind == Kind.STRING && !it.type.list }) {
                fail("$fqn.$propName", "@Searchable belongs on a non-hidden String property")
            }
            propName
        }
        val meta = metaAnnotation?.let { metaModel(fqn, name, c, it) }
        return EntityModel(
            fqn = fqn, name = name, plural = api?.string("plural").orEmpty().ifEmpty { plural(name) },
            table = tableName(c), mutations = mutations, bulk = bulk, searchable = searchable,
            fields = fields, constraints = (constraints(c, fields) + metaConstraints(c, metaAnnotation != null) + linkConstraints(c, linkProperty != null)).sortedBy { it.name },
            rules = implementor("ru.spliterash.core.validation.Rules", fqn)?.qualifiedName?.asString(),
            hooks = implementor(P + "CrudHooks", fqn)?.qualifiedName?.asString(),
            createHooks = implementor(P + "CreateHooks", fqn)?.qualifiedName?.asString(),
            updateHooks = implementor(P + "UpdateHooks", fqn)?.qualifiedName?.asString(),
            deleteHooks = implementor(P + "DeleteHooks", fqn)?.qualifiedName?.asString(),
            referenced = false,
            audited = c.hasAnnotation("org.hibernate.envers.Audited"),
            meta = meta,
            templated = linkProperty?.let { TemplatedModel(it.simpleName.asString(), emptyList()) },
            subscribe = api?.boolean("subscribe") ?: false,
            principal = api?.boolean("principal") ?: false,
        )
    }

    private fun metaModel(fqn: String, name: String, c: KSClassDeclaration, annotation: KSAnnotation): MetaModel {
        val holderFqn = annotation.klass("holder") ?: fail(fqn, "@Meta needs a holder")
        val holder = entityNames[holderFqn] ?: fail(fqn, "the holder $holderFqn of a meta must be an @Api entity")
        val holderClass = resolver.getClassDeclarationByName(resolver.getKSNameFromString(holderFqn))!!
        val mutations = annotation.boolean("mutations")
        if (mutations && "UPDATE" !in holderClass.annotation("Api")!!.enumNames("mutations")) {
            fail(fqn, "@Meta(mutations = true) changes the holder's meta with the right to update the holder: $holder needs ApiMutation.UPDATE")
        }
        if (holderClass.hasAnnotation("org.hibernate.envers.Audited") && !c.hasAnnotation("org.hibernate.envers.Audited")) {
            fail(fqn, "the holder $holder is audited, so its meta must be @Audited: the revision of a meta belongs to the change group of the holder")
        }
        val property = c.getAllSuperTypesDeclarations().flatMap { it.getDeclaredProperties() }.firstOrNull { it.simpleName.asString() == "holder" && it.hasBackingField }
            ?: fail(fqn, "a meta must declare the holder property: @ManyToOne(fetch = LAZY, optional = false) @JoinColumn(unique = true) override lateinit var holder: $holder")
        if (property.annotation("JoinColumn", "jakarta.persistence.")?.boolean("unique") != true) fail(fqn, "the holder column of a meta must be @JoinColumn(unique = true): the database guarantees one meta of a type per holder")
        val base = if (name.length > holder.length && name.startsWith(holder)) name.removePrefix(holder) else name
        return MetaModel(holder, holderFqn, (if (base.endsWith("Meta")) base else base + "Meta").replaceFirstChar { it.lowercase() }, mutations, annotation.boolean("restricted"))
    }

    private fun checkMetas(entities: List<EntityModel>) {
        val metas = entities.filter { it.meta != null }
        for ((key, group) in metas.groupBy { it.meta!!.holder to it.meta!!.field }) {
            if (group.size > 1) fail(key.first, "the metas ${group.joinToString { it.fqn }} give the same field '${key.second}'")
            entities.firstOrNull { it.name == key.first }?.fields?.firstOrNull { it.name == key.second }?.let { fail(group.single().fqn, "the field '${key.second}' of the meta is a property of ${key.first}") }
        }
    }

    /** @Input is checked before the persistent properties are picked: a hidden or computed property would otherwise drop out silently. */
    private fun checkInputs(fqn: String, c: KSClassDeclaration) {
        c.getAllSuperTypesDeclarations().flatMap { it.getDeclaredProperties() }.filter { it.hasAnnotation(P + "Input") }.forEach { p ->
            val where = "$fqn.${p.simpleName.asString()}"
            if (p.hasAnnotation(P + "Hidden")) fail(where, "@Hidden and @Input cannot be combined")
            if (!p.isPublic() || !p.hasBackingField || p.hasAnnotation("jakarta.persistence.Transient") || p.isDelegated()) fail(where, "@Input on a property that is not persistent")
        }
    }

    private fun implementor(superType: String, entityFqn: String): KSClassDeclaration? {
        val found = resolver.getAllFiles().flatMap { it.declarations }.filterIsInstance<KSClassDeclaration>().flatMap { flatten(it) }
            .filter { it.classKind == ClassKind.CLASS && Modifier.ABSTRACT !in it.modifiers }
            .filter { c -> c.getAllSuperTypes().any { st -> st.declaration.qualifiedName?.asString() == superType && st.arguments.firstOrNull()?.type?.resolve()?.declaration?.qualifiedName?.asString() == entityFqn } }
            .toList()
        if (found.size > 1) fail(entityFqn, "multiple implementations of ${superType.substringAfterLast('.')}: ${found.map { it.qualifiedName!!.asString() }.sorted().joinToString()}")
        return found.singleOrNull()
    }

    private fun extractExtras(entities: List<EntityModel>): Map<String, List<ExtraModel>> {
        val byFqn = entities.associateBy { it.fqn }
        val result = LinkedHashMap<String, MutableList<ExtraModel>>()
        val seen = HashMap<Pair<String, String>, String>()
        for (c in resolver.getSymbolsWithAnnotation(P + "ApiExtra").filterIsInstance<KSClassDeclaration>().sortedBy { it.qualifiedName!!.asString() }) {
            val fqn = c.qualifiedName!!.asString()
            if (Modifier.DATA !in c.modifiers || !c.isPublic()) fail(fqn, "@ApiExtra requires a public Kotlin data class")
            val ann = c.annotation("ApiExtra")!!
            val entityFqn = ann.klass("entity") ?: fail(fqn, "@ApiExtra needs an entity")
            val entity = byFqn[entityFqn] ?: fail(fqn, "@ApiExtra($entityFqn): not an @Api entity")
            val mutations = ann.enumNames("mutations").distinct()
            if (mutations.isEmpty()) fail(fqn, "@ApiExtra needs at least one mutation")
            if ("RESTORE" in mutations) fail(fqn, "@ApiExtra does not apply to ApiMutation.RESTORE, its input is fixed")
            for (m in mutations) {
                if (m !in entity.mutations) fail(fqn, "@ApiExtra targets $m on ${entity.name}, which does not enable ApiMutation.$m")
                seen.put(entityFqn to m, fqn)?.let { prev -> fail(fqn, "duplicate @ApiExtra for ${entity.name}.$m (already declared by $prev)") }
            }
            val params = c.primaryConstructor?.parameters ?: fail(fqn, "@ApiExtra data class needs a primary constructor")
            if (params.isEmpty()) fail(fqn, "@ApiExtra data class must declare at least one field")
            val props = c.getDeclaredProperties().associateBy { it.simpleName.asString() }
            val fields = params.map { p ->
                val name = p.name!!.asString()
                val where = "$fqn.$name"
                val type = typeOf(p.type.resolve(), where, p.type.resolve().isMarkedNullable)
                if (type.kind == Kind.ENTITY) fail(where, "@ApiExtra cannot take an entity directly: use UUID with @EntityReference(${type.name}::class)")
                val prop = props[name]
                val ref = p.annotation("EntityReference") ?: prop?.annotation("EntityReference")
                if (ref != null && type.kind != Kind.ID) fail(where, "@EntityReference belongs on a UUID property")
                val refName = ref?.klass("target")?.let { entityNames[it] ?: fail(where, "@EntityReference($it) points to a class that is not an @Api entity") }
                val restricted = p.annotation("Restricted") ?: prop?.annotation("Restricted")
                if (restricted != null && restricted.enumName("value") == "READ") fail(where, "@ApiExtra fields are input-only: @Restricted(Restrict.READ) has no effect")
                ExtraFieldModel(name, type, p.hasDefault, refName, restricted != null)
            }
            for (m in mutations) {
                val reserved = if (m == "DELETE") setOf("id", "expectedVersion") else entity.fields.filter { it.input }.map { Generator.inputName(it) }.toSet()
                fields.firstOrNull { it.name in reserved }?.let { fail("$fqn.${it.name}", "collides with existing field '${it.name}' of $m input of ${entity.name}") }
                result.getOrPut(entityFqn) { ArrayList() } += ExtraModel(m, fqn, fields)
            }
        }
        return result.mapValues { (_, list) -> list.sortedBy { it.mutation } }
    }

    private fun extractSecurityPredicates(entities: List<EntityModel>): List<SecurityPredicateModel> {
        val byFqn = entities.associateBy { it.fqn }
        val keywords = setOf("and", "or", "not", "in", "is", "null", "true", "false")
        val ident = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")
        val seen = HashMap<Pair<String, String>, String>()
        val out = ArrayList<SecurityPredicateModel>()
        for (c in resolver.getSymbolsWithAnnotation(P + "ApiSecurityPredicate").filterIsInstance<KSClassDeclaration>().sortedBy { it.qualifiedName!!.asString() }) {
            val fqn = c.qualifiedName!!.asString()
            if (Modifier.ABSTRACT in c.modifiers || c.classKind != ClassKind.CLASS) fail(fqn, "@ApiSecurityPredicate requires a concrete class")
            val ann = c.annotation("ApiSecurityPredicate")!!
            val entityFqn = ann.klass("entity") ?: fail(fqn, "@ApiSecurityPredicate needs an entity")
            val entity = byFqn[entityFqn] ?: fail(fqn, "@ApiSecurityPredicate($entityFqn): not an @Api entity")
            val name = ann.string("name")
            if (!ident.matches(name) || name in keywords) fail(fqn, "@ApiSecurityPredicate name '$name' is not a valid condition identifier")
            if (entity.fields.any { it.name == name }) fail(fqn, "@ApiSecurityPredicate name '$name' collides with field '${entity.name}.$name'")
            val matchesInterface = c.getAllSuperTypes().any { st ->
                st.declaration.qualifiedName?.asString() == "ru.spliterash.core.security.policy.SecurityPredicate" &&
                    st.arguments.firstOrNull()?.type?.resolve()?.declaration?.qualifiedName?.asString() == entityFqn
            }
            if (!matchesInterface) fail(fqn, "@ApiSecurityPredicate(${entity.name}::class, \"$name\") class must implement SecurityPredicate<${entity.name}>")
            seen.put(entity.name to name, fqn)?.let { prev -> fail(fqn, "duplicate @ApiSecurityPredicate '$name' on ${entity.name} (already declared by $prev)") }
            out += SecurityPredicateModel(entity.name, name, fqn)
        }
        return out.sortedWith(compareBy({ it.entity }, { it.name }))
    }

    private fun flatten(c: KSClassDeclaration): List<KSClassDeclaration> = listOf(c) + c.declarations.filterIsInstance<KSClassDeclaration>().flatMap { flatten(it) }

    private fun KSClassDeclaration.persistentProperties(): List<KSPropertyDeclaration> =
        getAllSuperTypesDeclarations().flatMap { it.getDeclaredProperties() }
            .filter { it.isPublic() && it.hasBackingField && !it.hasAnnotation("jakarta.persistence.Transient") && !it.hasAnnotation(P + "Hidden") && !it.isDelegated() }
            .distinctBy { it.simpleName.asString() }
            .sortedBy { it.simpleName.asString() }
            .toList()

    private fun KSClassDeclaration.getAllSuperTypesDeclarations(): Sequence<KSClassDeclaration> =
        (sequenceOf(this) + getAllSuperTypes().mapNotNull { it.declaration as? KSClassDeclaration }.filter { it.qualifiedName?.asString() != "kotlin.Any" })

    private fun fieldOf(owner: String, table: String, p: KSPropertyDeclaration): FieldModel {
        val where = "$owner.${p.simpleName.asString()}"
        val input = p.hasAnnotation(P + "Input")
        if (input && p.hasAnnotation(P + "Hidden")) fail(where, "@Hidden and @Input cannot be combined")
        if (input && !p.hasBackingField) fail(where, "@Input on a property that is not persistent")
        val type = typeOf(p.type.resolve(), where, p.type.resolve().isMarkedNullable)
        val connectionAnn = p.annotation("Connection")
        val connection = connectionAnn?.string("name")
        val connectionRestricted = connectionAnn?.boolean("restricted") ?: false
        if (connection != null && (type.kind != Kind.ENTITY || type.list || !p.hasAnnotation("jakarta.persistence.ManyToOne"))) {
            fail(where, "@Connection belongs on a @ManyToOne property")
        }
        if (type.kind == Kind.ENTITY && !p.hasAnnotation("jakarta.persistence.ManyToOne") && !p.hasAnnotation("jakarta.persistence.OneToOne")) {
            fail(where, "a reference to an entity must be a @ManyToOne or @OneToOne property (to-many relations are exposed with @Connection on the child)")
        }
        val required = Modifier.LATEINIT in p.modifiers
        // An explicit @JoinColumn(foreignKey = ForeignKey(name = …)) still wins; otherwise the naming strategy of sp-core names the key.
        val fk = if (type.kind == Kind.ENTITY && !type.list && !isInverseSide(p)) foreignKeyName(table, p) else null
        val restricted = p.annotation("Restricted")
        val restrictMode = restricted?.enumName("value") ?: "READ_WRITE"
        val restrictedRead = restricted != null && (restrictMode == "READ_WRITE" || restrictMode == "READ")
        val restrictedWrite = restricted != null && input && (restrictMode == "READ_WRITE" || restrictMode == "WRITE")
        if (restricted != null && !restrictedRead && !restrictedWrite) {
            fail(where, "@Restricted(Restrict.WRITE) requires @Input")
        }
        val filterable = p.hasAnnotation(P + "Filterable")
        if (filterable && !(type.kind == Kind.OBJECT && type.list && json.getValue(type.fqn).fields.all { !it.type.list && it.type.kind in PLAIN_JSON })) {
            fail(where, "@Filterable belongs on a list of a data class of texts, numbers and booleans")
        }
        return FieldModel(p.simpleName.asString(), type, input, required, connection, connectionRestricted, null, false, fk, restrictedRead, restrictedWrite, filterable)
    }

    // ---- types

    private fun typeOf(t: KSType, where: String, nullable: Boolean, list: Boolean = false): TypeRef {
        val decl = t.declaration
        val q = decl.qualifiedName?.asString() ?: fail(where, "unsupported type $t")
        when (q) {
            "kotlin.collections.List", "kotlin.collections.Collection", "kotlin.collections.Set", "kotlin.collections.MutableList" -> {
                if (list) fail(where, "nested lists are not supported")
                val arg = t.arguments.singleOrNull()?.type?.resolve() ?: fail(where, "a list needs an element type")
                if (arg.isMarkedNullable) fail(where, "list elements must not be nullable")
                return typeOf(arg, where, nullable, list = true)
            }
        }
        fun scalar(kind: Kind, name: String) = TypeRef(kind, name, q, list, nullable)
        return when (q) {
            "kotlin.String" -> scalar(Kind.STRING, "String")
            "kotlin.Int" -> scalar(Kind.INT, "Int")
            "kotlin.Long" -> scalar(Kind.LONG, "Long")
            "kotlin.Double" -> scalar(Kind.DOUBLE, "Float")
            "kotlin.Boolean" -> scalar(Kind.BOOLEAN, "Boolean")
            "java.util.UUID" -> scalar(Kind.ID, "ID")
            "java.time.Instant" -> scalar(Kind.INSTANT, "Instant")
            "java.time.Duration" -> scalar(Kind.DURATION, "Duration")
            else -> {
                val c = decl as? KSClassDeclaration ?: fail(where, "unsupported type $q")
                when {
                    c.classKind == ClassKind.ENUM_CLASS -> TypeRef(Kind.ENUM, enumModel(c).name, q, list, nullable)
                    c.hasAnnotation(ENTITY) -> {
                        val name = entityNames[q] ?: fail(where, "refers to entity $q, which is not an @Api type; mark the property @Hidden or the entity @Api")
                        TypeRef(Kind.ENTITY, name, q, list, nullable)
                    }
                    Modifier.SEALED in c.modifiers || c.hasAnnotation(P + "ApiPolymorphic") -> TypeRef(Kind.POLY, jsonModel(c).name, q, list, nullable)
                    Modifier.DATA in c.modifiers -> TypeRef(Kind.OBJECT, jsonModel(c).name, q, list, nullable)
                    else -> fail(where, "the type $q cannot be expressed in GraphQL (supported: String, Int, Long, Double, Boolean, UUID, Instant, Duration, enums, @Api entities, data classes, sealed hierarchies, @ApiPolymorphic interfaces and lists of them); mark the property @Hidden")
                }
            }
        }
    }

    private fun enumModel(c: KSClassDeclaration): EnumModel = enums.getOrPut(c.qualifiedName!!.asString()) {
        val values = c.declarations.filterIsInstance<KSClassDeclaration>().filter { it.classKind == ClassKind.ENUM_ENTRY }.map { it.simpleName.asString() }.toList()
        EnumModel(c.qualifiedName!!.asString(), c.annotation("ApiName")?.string("value") ?: c.simpleName.asString(), values)
    }

    private fun jsonModel(c: KSClassDeclaration, parent: String? = null, rename: String? = null): JsonModel {
        val fqn = c.qualifiedName!!.asString()
        json[fqn]?.let { return it }
        val name = rename ?: c.annotation("ApiName")?.string("value") ?: c.simpleName.asString()
        val sealed = Modifier.SEALED in c.modifiers
        if (sealed || c.hasAnnotation(P + "ApiPolymorphic")) {
            val subs = if (sealed) c.getSealedSubclasses().filter { Modifier.ABSTRACT !in it.modifiers && Modifier.SEALED !in it.modifiers }.toList() else variants(c)
            if (subs.isEmpty()) fail(fqn, "a polymorphic type needs at least one variant" + if (sealed) "" else ": annotate its implementations in this module with @ApiVariant")
            // Placeholder first: a subtype may refer back to the root.
            json[fqn] = JsonModel(fqn, name, emptyList(), true, emptyList(), parent)
            val subtypes = subs.map { s -> SubtypeModel(s.qualifiedName!!.asString(), if (sealed) discriminator(s, c) else variantKey(s)) }.sortedBy { it.key }
            subtypes.groupBy { it.key }.filterValues { it.size > 1 }.forEach { (k, v) -> fail(fqn, "two subtypes have the discriminator '$k': ${v.joinToString { it.fqn }}") }
            subs.forEach { jsonModel(it, fqn) }
            return JsonModel(fqn, name, emptyList(), true, subtypes, parent).also { json[fqn] = it }
        }
        json[fqn] = JsonModel(fqn, name, emptyList(), false, emptyList(), parent)
        val params = c.primaryConstructor?.parameters ?: fail(fqn, "a JSON class needs a primary constructor")
        val fields = params.map { p ->
            val where = "$fqn.${p.name!!.asString()}"
            val type = typeOf(p.type.resolve(), where, p.type.resolve().isMarkedNullable)
            val ref = p.annotation("EntityReference")
            val target = ref?.klass("target")
            if (ref != null && (type.kind != Kind.ID)) fail(where, "@EntityReference belongs on a UUID property")
            val refName = target?.let { entityNames[it] ?: fail(where, "@EntityReference($it) points to a class that is not an @Api entity") }
            val name = p.name!!.asString()
            FieldModel(name, type, input = true, required = !p.hasDefault && !type.nullable, refTarget = refName, refField = refName?.let { referenceField(name, params) }, acyclic = ref?.boolean("acyclic") == true)
        }
        return JsonModel(fqn, name, fields, false, emptyList(), parent).also { json[fqn] = it }
    }

    /** `packId` gives `pack` and `packIds` gives `packs`, unless the class has a property of that name. */
    private fun referenceField(id: String, params: List<KSValueParameter>): String? = when {
        id.endsWith("Ids") -> id.removeSuffix("Ids") + "s"
        id.endsWith("Id") -> id.removeSuffix("Id")
        else -> null
    }?.takeIf { name -> name.isNotEmpty() && params.none { it.name?.asString() == name } }

    /** The classes of this module annotated with @ApiVariant that implement the interface, wherever they are declared. */
    private fun variants(root: KSClassDeclaration): List<KSClassDeclaration> {
        val rootName = root.qualifiedName!!.asString()
        return resolver.getSymbolsWithAnnotation(P + "ApiVariant").filterIsInstance<KSClassDeclaration>()
            .filter { v -> Modifier.ABSTRACT !in v.modifiers && v.classKind == ClassKind.CLASS && v.getAllSuperTypes().any { it.declaration.qualifiedName?.asString() == rootName } }.toList()
    }

    private fun variantKey(variant: KSClassDeclaration): String {
        val key = variant.annotation("ApiVariant")?.string("value").orEmpty()
        if (key.isBlank()) fail(variant.qualifiedName!!.asString(), "@ApiVariant needs a non-blank key")
        return key
    }

    private fun discriminator(sub: KSClassDeclaration, root: KSClassDeclaration): String {
        sub.annotation("ApiName")?.string("value")?.let { return it }
        val rootName = root.simpleName.asString()
        val simple = sub.simpleName.asString()
        val short = if (simple.endsWith(rootName) && simple.length > rootName.length) simple.removeSuffix(rootName) else simple
        return short.replaceFirstChar { it.lowercase() }
    }

    // ---- constraints

    private fun isInverseSide(p: KSPropertyDeclaration) = p.annotation("OneToOne", "jakarta.persistence.")?.string("mappedBy")?.isNotEmpty() == true

    /** The column of a to-one property (`category` → `category_id`) or a plain one. */
    private fun joinColumnName(p: KSPropertyDeclaration): String =
        p.annotation("JoinColumn", "jakarta.persistence.")?.string("name")?.ifEmpty { null } ?: (ConstraintNames.snake(p.simpleName.asString()) + "_id")

    private fun columnName(p: KSPropertyDeclaration): String =
        if (p.hasAnnotation("jakarta.persistence.ManyToOne") || p.hasAnnotation("jakarta.persistence.OneToOne")) joinColumnName(p)
        else p.annotation("Column", "jakarta.persistence.")?.string("name")?.ifEmpty { null } ?: ConstraintNames.snake(p.simpleName.asString())

    private fun foreignKeyName(table: String, p: KSPropertyDeclaration): String =
        p.annotation("JoinColumn", "jakarta.persistence.")?.annotation("foreignKey")?.string("name")?.ifEmpty { null }
            ?: ConstraintNames.foreignKey(table, listOf(joinColumnName(p)))

    private fun tableName(c: KSClassDeclaration): String {
        val table = c.annotation("Table", "jakarta.persistence.")?.string("name")?.ifEmpty { null }
        val entityName = c.annotation("Entity", "jakarta.persistence.")?.string("name")?.ifEmpty { null }
        return table ?: snake(entityName ?: c.simpleName.asString())
    }

    private fun constraints(c: KSClassDeclaration, fields: List<FieldModel>): List<ConstraintModel> {
        val result = ArrayList<ConstraintModel>()
        val allPersistent = c.getAllSuperTypesDeclarations().flatMap { it.getDeclaredProperties() }
            .filter { it.hasBackingField && !it.hasAnnotation("jakarta.persistence.Transient") && !it.isDelegated() }
            .toList()
        fun visibleField(column: String): String? {
            fields.firstOrNull { snake(it.name) == column || (it.type.kind == Kind.ENTITY && snake(it.name) + "_id" == column) }?.let { return it.name }
            if (allPersistent.any { columnName(it) == column || joinColumnName(it) == column }) return null
            fail(c.qualifiedName!!.asString(), "constraint column '$column' matches no property")
        }
        val table = c.annotation("Table", "jakarta.persistence.")
        table?.annotationList("uniqueConstraints")?.forEach { u ->
            val columns = u.stringList("columnNames")
            result += ConstraintModel(u.string("name").ifEmpty { ConstraintNames.inlineUnique(tableName(c), columns) }, "UNIQUE", columns.mapNotNull(::visibleField))
        }
        table?.annotationList("indexes")?.filter { it.boolean("unique") }?.forEach { i ->
            val columns = i.string("columnList").split(',').map { it.trim().substringBefore(' ') }
            result += ConstraintModel(i.string("name").ifEmpty { ConstraintNames.inlineUnique(tableName(c), columns) }, "UNIQUE", columns.mapNotNull(::visibleField))
        }
        fun readDbConstraints(annotations: Sequence<KSAnnotation>, where: String, propertyName: String?) {
            fun handle(a: KSAnnotation) {
                if (a.annotationType.resolve().declaration.qualifiedName?.asString() == P + "DbConstraint") {
                    val constraintName = a.string("name").ifEmpty { fail(where, "@DbConstraint needs a name") }
                    val declaredFields = a.stringList("fields")
                    val resolved = if (propertyName != null) {
                        if (declaredFields.isNotEmpty()) fail(where, "@DbConstraint on a property cannot specify fields")
                        listOf(propertyName)
                    } else {
                        if (declaredFields.isEmpty()) fail(where, "@DbConstraint on a class needs fields")
                        declaredFields.onEach { f -> if (fields.none { it.name == f }) fail(where, "@DbConstraint field '$f' does not exist") }
                    }
                    result += ConstraintModel(constraintName, "DB", resolved)
                } else {
                    @Suppress("UNCHECKED_CAST")
                    ((a.arg("value") as? List<KSAnnotation>).orEmpty()).forEach(::handle)
                }
            }
            annotations.filter { it.shortName.asString() == "DbConstraint" || it.shortName.asString() == "Container" }.forEach(::handle)
        }
        readDbConstraints(c.annotations, c.qualifiedName!!.asString(), null)
        c.persistentProperties().filter { p -> fields.any { it.name == p.simpleName.asString() } }.forEach { p ->
            readDbConstraints(p.annotations, "${c.qualifiedName!!.asString()}.${p.simpleName.asString()}", p.simpleName.asString())
            if (p.annotation("Column", "jakarta.persistence.")?.boolean("unique") == true || p.annotation("JoinColumn", "jakarta.persistence.")?.boolean("unique") == true) {
                result += ConstraintModel(ConstraintNames.inlineUnique(tableName(c), listOf(columnName(p))), "UNIQUE", listOf(p.simpleName.asString()))
            }
        }
        fields.filter { it.fkName != null }.forEach { result += ConstraintModel(it.fkName!!, "FK", listOf(it.name)) }
        return result.sortedBy { it.name }
    }

    /** The foreign key and the unique column of the holder of a meta: the database has them, the catalog lists them. */
    private fun metaConstraints(c: KSClassDeclaration, meta: Boolean): List<ConstraintModel> {
        if (!meta) return emptyList()
        val holder = c.getAllSuperTypesDeclarations().flatMap { it.getDeclaredProperties() }.first { it.simpleName.asString() == "holder" && it.hasBackingField }
        return listOfNotNull(fieldOf(c.qualifiedName!!.asString(), tableName(c), holder).fkName?.let { ConstraintModel(it, "DB", emptyList()) }, ConstraintModel(ConstraintNames.inlineUnique(tableName(c), listOf(joinColumnName(holder))), "DB", emptyList()))
    }

    /** What the template link adds to the table of a templated entity: the key of the instance, the all-or-nothing check and the unique key (the static SQL). */
    private fun linkConstraints(c: KSClassDeclaration, templated: Boolean): List<ConstraintModel> {
        if (!templated) return emptyList()
        val table = tableName(c)
        return listOf(ConstraintNames.foreignKey(table, listOf("template_instance_id")), table + "_template_link_chk", table + "_template_key_uq").map { ConstraintModel(it, "DB", emptyList()) }
    }

    // ---- references, connections

    private fun references(entities: List<EntityModel>, all: List<KSClassDeclaration>): List<ReferenceModel> {
        val result = ArrayList<ReferenceModel>()
        for (e in entities) for (f in e.fields) {
            if (f.input) requireReferences(f.type, emptySet())
            if (f.type.kind == Kind.ENTITY && !f.type.list) result += ReferenceModel(e.name, f.name, f.type.name, "FK", null, false, f.fkName)
            collectJson(f.type, emptyList(), emptyList()) { target, path, acyclic ->
                result += ReferenceModel(e.name, f.name, target, "JSON", path, acyclic, null)
            }
        }
        // Foreign keys of entities that are not part of the API still block a delete.
        for (c in all) {
            if (entityNames.containsKey(c.qualifiedName!!.asString())) continue
            for (p in c.persistentPropertiesLenient()) {
                val t = p.type.resolve().declaration.qualifiedName?.asString() ?: continue
                val target = entityNames[t] ?: continue
                if (p.hasAnnotation("jakarta.persistence.ManyToOne")) {
                    result += ReferenceModel(c.simpleName.asString(), p.simpleName.asString(), target, "FK", null, false, foreignKeyName(tableName(c), p))
                }
            }
        }
        return result.sortedWith(compareBy({ it.owner }, { it.field }, { it.target }, { it.kind }))
    }

    private fun KSClassDeclaration.persistentPropertiesLenient(): List<KSPropertyDeclaration> =
        getDeclaredProperties().filter { it.hasBackingField }.toList()

    /** An id a client writes into JSON must say what it refers to: no foreign key would notice that the target is gone. */
    private fun requireReferences(t: TypeRef, seen: Set<String>) {
        if (t.fqn in seen) return
        val model = json[t.fqn] ?: return
        for (m in listOf(model) + model.subtypes.mapNotNull { json[it.fqn] }) for (f in m.fields) {
            if (f.type.kind == Kind.ID && f.refTarget == null) fail("${m.fqn}.${f.name}", "an id inside an @Input JSON value needs @EntityReference(Target::class)")
            requireReferences(f.type, seen + t.fqn)
        }
    }

    /** Walks a JSON type and reports every id that refers to an entity, with the JSON path to it. */
    private fun collectJson(t: TypeRef, hops: List<String>, seen: List<String>, report: (String, String, Boolean) -> Unit) {
        if (t.kind != Kind.OBJECT && t.kind != Kind.POLY) return
        val model = json[t.fqn] ?: return
        if (t.fqn in seen) return
        // A type that contains itself is searched at any depth.
        val base = hops + listOfNotNull(if (t.list) "[*]" else null, if (JsonModel.recursive(t.fqn, json)) ".**" else null)
        if (model.poly) {
            for (s in model.subtypes) {
                val sub = json[s.fqn] ?: continue
                for (f in sub.fields) walkField(f, base, "@.\"@type\" == \"${s.key}\"", seen + t.fqn, report)
            }
        } else for (f in model.fields) walkField(f, base, null, seen + t.fqn, report)
    }

    private fun walkField(f: FieldModel, base: List<String>, filter: String?, seen: List<String>, report: (String, String, Boolean) -> Unit) {
        val prefix = base.toMutableList()
        if (filter != null) prefix += " ? ($filter)"
        if (f.refTarget != null) {
            val element = if (f.type.list) "${f.name}[*]" else f.name
            report(f.refTarget, "$" + prefix.joinToString("").replace("[*] ? ", "[*] ? ") + ".$element", f.acyclic)
        } else collectJson(f.type, prefix + ".${f.name}", seen, report)
    }

    private fun connections(api: List<KSClassDeclaration>, entities: List<EntityModel>): List<ConnectionModel> {
        val result = ArrayList<ConnectionModel>()
        for (e in entities) for (f in e.fields.filter { it.connection != null }) {
            result += ConnectionModel(f.type.name, f.connection!!, e.name, f.name, null, null, f.connectionRestricted)
        }
        resolver.getAllFiles().flatMap { it.declarations }.filterIsInstance<KSClassDeclaration>().flatMap { flatten(it) }.forEach { c ->
            val st = c.getAllSuperTypes().firstOrNull { it.declaration.qualifiedName?.asString() == P + "Connections" } ?: return@forEach
            val parent = st.arguments.first().type!!.resolve().declaration.qualifiedName!!.asString()
            val parentName = entityNames[parent] ?: fail(c.qualifiedName!!.asString(), "Connections<$parent>: the parent is not an @Api entity")
            for (fn in c.getDeclaredFunctions().filter { it.hasAnnotation(P + "Connection") }) {
                val childType = fn.returnType!!.resolve()
                val value = childType.arguments.getOrNull(1)?.type?.resolve()?.arguments?.firstOrNull()?.type?.resolve()
                val child = value?.declaration?.qualifiedName?.asString()?.let { entityNames[it] }
                    ?: fail("${c.qualifiedName!!.asString()}.${fn.simpleName.asString()}", "a @Connection function must return Map<UUID, List<Child>> of an @Api entity")
                val conn = fn.annotation("Connection")!!
                result += ConnectionModel(parentName, conn.string("name"), child, null, fn.simpleName.asString(), c.qualifiedName!!.asString(), conn.boolean("restricted"))
            }
        }
        for (m in stateMachines()) if (m.logged && m.entityName != null) {
            result += ConnectionModel(m.entityName, "transitions", "StateTransition", null, "transitions", null)
        }
        return result.sortedWith(compareBy({ it.parent }, { it.name }))
    }

    /** A class that extends `StateMachine`: its entity (when that is an @Api entity), whether it keeps a journal, and the name of the state property. */
    class MachineDeclaration(val fqn: String, val name: String, val entityFqn: String, val entityName: String?, val logged: Boolean)

    fun stateMachines(): List<MachineDeclaration> {
        val result = ArrayList<MachineDeclaration>()
        resolver.getAllFiles().flatMap { it.declarations }.filterIsInstance<KSClassDeclaration>().flatMap { flatten(it) }.forEach { c ->
            if (c.classKind != ClassKind.CLASS || Modifier.ABSTRACT in c.modifiers) return@forEach
            val machine = c.getAllSuperTypes().firstOrNull { it.declaration.qualifiedName?.asString() == STATE_MACHINE } ?: return@forEach
            val entity = machine.arguments.firstOrNull()?.type?.resolve()?.declaration?.qualifiedName?.asString() ?: return@forEach
            result += MachineDeclaration(
                c.qualifiedName!!.asString(), c.simpleName.asString(), entity, entityNames[entity],
                c.annotation("StateMachineOptions")?.boolean("log") == true,
            )
        }
        return result.sortedBy { it.fqn }
    }

    // ---- actions, errors, dispatchers

    private fun actions(): List<ActionModel> {
        val result = ArrayList<ActionModel>()
        resolver.getAllFiles().flatMap { it.declarations }.filterIsInstance<KSClassDeclaration>().flatMap { flatten(it) }.forEach { c ->
            val supers = c.getAllSuperTypes().toList()
            val entityActions = supers.firstOrNull { it.declaration.qualifiedName?.asString() == P + "EntityActions" }
            val global = supers.any { it.declaration.qualifiedName?.asString() == P + "GlobalActions" }
            if (entityActions == null && !global) return@forEach
            val entityFqn = entityActions?.arguments?.first()?.type?.resolve()?.declaration?.qualifiedName?.asString()
            val entityName = entityFqn?.let { entityNames[it] ?: fail(c.qualifiedName!!.asString(), "EntityActions<$it>: not an @Api entity") }
            for (fn in c.getDeclaredFunctions().filter { it.hasAnnotation(P + "Action") }) {
                val where = "${c.qualifiedName!!.asString()}.${fn.simpleName.asString()}"
                val params = fn.parameters.drop(if (entityName != null) 1 else 0).map { p ->
                    val t = p.type.resolve()
                    val ref = try { typeOf(t, where, t.isMarkedNullable) } catch (e: ApiModelException) { fail(where, "the parameter '${p.name?.asString()}' cannot be expressed in GraphQL: ${e.message}") }
                    if (ref.kind in setOf(Kind.POLY, Kind.ENTITY)) fail(where, "the parameter '${p.name?.asString()}' has a type that cannot be an action argument (only scalars, enums, data classes and lists of them)")
                    ActionParam(p.name!!.asString(), ref)
                }
                val rt = fn.returnType!!.resolve()
                val result0 = if (rt.declaration.qualifiedName?.asString() == "kotlin.Unit") null
                    else typeOf(rt, where, rt.isMarkedNullable).also { if (it.kind == Kind.POLY || (it.kind == Kind.OBJECT && (it.list || it.nullable))) fail(where, "an action returns Unit, a scalar, an enum, a data class or an @Api entity") }
                val action = fn.annotation("Action")!!
                val name = action.string("name").ifEmpty { fn.simpleName.asString() }
                val transactional = action.arg("transactional") as? Boolean ?: true
                if (!transactional && entityName != null) fail(where, "an action of an entity is always transactional: it loads the entity; only a global action can be @Action(transactional = false)")
                result += ActionModel(c.simpleName.asString(), c.qualifiedName!!.asString(), name, fn.simpleName.asString(), entityName, params, result0, transactional = transactional)
            }
        }
        return result.sortedWith(compareBy({ it.entity ?: "" }, { it.name }))
    }

    private fun errorModels(): List<ErrorModel> {
        val result = ArrayList<ErrorModel>()
        resolver.getAllFiles().flatMap { it.declarations }.filterIsInstance<KSClassDeclaration>().flatMap { flatten(it) }.forEach { c ->
            val supers = c.getAllSuperTypes().mapNotNull { it.declaration.qualifiedName?.asString() }.toSet()
            val category = when {
                P + "DomainErrorException" in supers -> "DOMAIN"
                P + "CommonErrorException" in supers -> "COMMON"
                else -> return@forEach
            }
            if (Modifier.ABSTRACT in c.modifiers || c.classKind != ClassKind.CLASS) return@forEach
            val fqn = c.qualifiedName!!.asString()
            val fields = (c.primaryConstructor?.parameters.orEmpty()).filter { it.isVal }.map { p ->
                val t = typeOf(p.type.resolve(), "$fqn.${p.name!!.asString()}", p.type.resolve().isMarkedNullable)
                FieldModel(p.name!!.asString(), t)
            }
            result += ErrorModel(fqn, c.simpleName.asString().let { if (it.endsWith("Exception") && it.length > 9) it.removeSuffix("Exception") else it }, category, fields)
        }
        return result.sortedBy { it.fqn }
    }

    private fun filterOperations(): List<FilterOperationModel> = resolver.getSymbolsWithAnnotation(P + "ApiFilterOperation").filterIsInstance<KSClassDeclaration>().map { c ->
        val a = c.annotation("ApiFilterOperation")!!
        val fqn = c.qualifiedName!!.asString()
        val filters = a.enumNames("filters")
        if (filters.isEmpty()) fail(fqn, "@ApiFilterOperation needs at least one filter kind")
        FilterOperationModel(fqn, a.string("name"), filters, a.string("valueType"))
    }.sortedBy { it.name }.toList()

    private fun dispatchers(): List<DispatcherModel> {
        val result = ArrayList<DispatcherModel>()
        for (root in resolver.getSymbolsWithAnnotation(P + "ExhaustiveHandler").filterIsInstance<KSClassDeclaration>()) {
            val rootFqn = root.qualifiedName!!.asString()
            val handler = root.annotation("ExhaustiveHandler")!!.klass("handler") ?: fail(rootFqn, "@ExhaustiveHandler needs a handler interface")
            val subs = root.getSealedSubclasses().filter { Modifier.ABSTRACT !in it.modifiers && Modifier.SEALED !in it.modifiers }.map { it.qualifiedName!!.asString() }.sorted().toList()
            val impls = resolver.getAllFiles().flatMap { it.declarations }.filterIsInstance<KSClassDeclaration>().flatMap { flatten(it) }
                .filter { Modifier.ABSTRACT !in it.modifiers && it.classKind == ClassKind.CLASS }
                .flatMap { c -> c.getAllSuperTypes().filter { it.declaration.qualifiedName?.asString() == handler }.map { c to it.arguments.first().type!!.resolve().declaration.qualifiedName!!.asString() } }.toList()
            for (s in subs) {
                val found = impls.filter { it.second == s }.map { it.first.qualifiedName!!.asString() }
                if (found.isEmpty()) fail(rootFqn, "the subtype ${s.substringAfterLast('.')} has no ${handler.substringAfterLast('.')}<${s.substringAfterLast('.')}> (expected an implementation of $handler)")
                if (found.size > 1) fail(rootFqn, "the subtype ${s.substringAfterLast('.')} has two handlers: ${found.sorted().joinToString()}")
            }
            result += DispatcherModel(rootFqn, handler, subs)
        }
        return result.sortedBy { it.root }
    }

    // ---- annotation helpers

    private fun KSAnnotated.hasAnnotation(qualified: String) = annotations.any { it.annotationType.resolve().declaration.qualifiedName?.asString() == qualified }

    private fun KSAnnotated.annotation(short: String, pkg: String = P): KSAnnotation? =
        annotations.firstOrNull { it.annotationType.resolve().declaration.qualifiedName?.asString() == pkg + short }

    private fun KSAnnotation.arg(name: String): Any? = arguments.firstOrNull { it.name?.asString() == name }?.value
    private fun KSAnnotation.string(name: String): String = arg(name) as? String ?: ""
    private fun KSAnnotation.boolean(name: String, default: Boolean = false): Boolean = arg(name) as? Boolean ?: default
    @Suppress("UNCHECKED_CAST")
    private fun KSAnnotation.stringList(name: String): List<String> = (arg(name) as? List<String>).orEmpty()
    private fun KSAnnotation.enumName(name: String): String? =
        arg(name)?.let { (it as? KSType)?.declaration?.simpleName?.asString() ?: (it as? KSClassDeclaration)?.simpleName?.asString() ?: it.toString().substringAfterLast('.') }
    private fun KSAnnotation.enumNames(name: String): List<String> =
        (arg(name) as? List<*>).orEmpty().map { (it as? KSType)?.declaration?.simpleName?.asString() ?: it.toString().substringAfterLast('.') }
    private fun KSAnnotation.klass(name: String): String? = (arg(name) as? KSType)?.declaration?.qualifiedName?.asString()
    private fun KSAnnotation.annotation(name: String): KSAnnotation? = arg(name) as? KSAnnotation
    @Suppress("UNCHECKED_CAST")
    private fun KSAnnotation.annotationList(name: String): List<KSAnnotation> = (arg(name) as? List<KSAnnotation>).orEmpty()

    companion object {
        private val PLAIN_JSON = setOf(Kind.STRING, Kind.INT, Kind.LONG, Kind.DOUBLE, Kind.BOOLEAN)

        fun snake(s: String): String = ConstraintNames.snake(s)

        /** English plural of a lower camel type name: \`category\` → \`categories\`, \`box\` → \`boxes\`, \`product\` → \`products\`. */
        fun plural(typeName: String): String {
            val w = typeName.replaceFirstChar { it.lowercase() }
            return when {
                Regex(".*[^aeiou]y$").matches(w) -> w.dropLast(1) + "ies"
                Regex(".*(s|x|z|ch|sh)$").matches(w) -> w + "es"
                else -> w + "s"
            }
        }
    }
}
